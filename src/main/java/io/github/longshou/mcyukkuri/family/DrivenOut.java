package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.dialogue.SpeechTurn;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.SpeciesLife;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.Ousting;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Departure;
import io.github.longshou.mcyukkuri.social.SeveranceReaction;
import io.github.longshou.mcyukkuri.social.SeveranceReaction.ParentStepInAnswer;
import io.github.longshou.mcyukkuri.social.SeveranceVerdict.Verdict;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * The child side of a parent's verdict to drive it out (docs/FEATURES.md 载重与断亲). The parent only gives the order; the child owns
 * its departure: once it stands on dry ground it answers by its own character (it pleads and steps up to her, protests, or only
 * stares), turns, and walks away over dry ground ({@link Departure}, the same exit the mould exile takes) until it is truly gone, out
 * of her sight or far off. Only then is the tie cut ({@link Departure#parted}: the child no longer expects her, she does not take it
 * back), the home it had released, and its siblings and a tearful parent left with the parting feeling. A child that never gets
 * away within {@link #WINDOW} is not cut and is her child again.
 * <p>From the order until the cut the child is no longer hers ({@link Bonds#parentOf}) and does not look for her ({@link FamilyLife#expectsCare}).
 */
public final class DrivenOut extends DriveGoal implements MotorOwner {
    public enum Phase { NONE, WAITING, GOING }
    /** Phases of a bold attached sibling stepping between the parent and the driven child to plead (a plea, never a veto). */
    private enum StepIn { NONE, WALKING, PLEADING, STEP_ASIDE, DONE }

    /** Ticks an order stays owed (the child must first reach dry ground; the walk itself is limited by {@link Departure}). */
    private static final int WINDOW = 2400, BUDGET = 5000;
    /** A shore watch runs until the tie is cut (the child's own walk budget). */
    private static final int WATCH_CAP = BUDGET;
    /** The range it is driven out of (blocks round where she stood), the sight it counts as gone from, and the distance that is gone anyway. */
    private static final int RANGE = 7, GONE_NEAR = 8, GONE_FAR = 16, SIBLING_SIGHT = 12, SAY_PRIORITY = 4;
    /** Finite budgets (ticks) for a sibling that has stepped in: holding its plea for the parent to hear, waiting for the parent's answer,
     *  and reacting/stepping aside afterwards. Every step falls back cleanly when its budget runs out; the walk up to them, however far
     *  the sibling stood, ends by itself when it gets no nearer. */
    private static final int PLEA_HEAR_TICKS = 35, STEPIN_PLEA_CAP = 300, STEPIN_ASIDE_CAP = 80;
    /** Read-only public cue emitted by a child when its departure finishes and the tie is cut. */
    public record DepartedCue(UUID parent, UUID child, long at) {}
    /** Ticks a finished departure cue stays readable for nearby watching siblings. */
    private static final int DEPARTED_CUE_TTL = 200;
    /** Front-shield angles (degrees) tried around the parent->child line when the exact midpoint is blocked. */
    private static final double[] SHIELD_ANGLES = {25, -25, 50, -50};

    private final YukkuriEntity entity;
    private final Departure departure;
    private Departure.BannedRange banned;
    // Public cues owned and published by this body itself when it is driven out.
    private UUID driver;
    private Verdict verdict;
    private String reason = "";
    private Phase phase = Phase.NONE;
    private long orderedAt, turnedAt, rebuffedAt, deadline;
    private DepartedCue departedCue;
    private Vec3 centre;
    private boolean begun;
    // Self-owned listener/witness state (never written by another body).
    private UUID watchParent, watchChild, listeningParent;
    private String watchFace, stepInFallbackReason;
    private StepIn stepIn = StepIn.NONE;
    private Action stepInAction;
    private long watchUntil, watchOrderBy, stepInDeadline, stepInStartedAt, pleaSpokenAt, pleaTurnExpiresAt;
    private long listeningVerdictAt, seenVerdictAt, seenRebuffAt, seenTurnAt, seenMissedTurnAt, seenDepartedAt;
    private Vec3 stepInParentStart, stepInChildStart;
    private boolean sawDeparture, stepInArrived, stepInRetargeted, stepInAfterDone, stepInAsideMoved;

    public DrivenOut(YukkuriEntity entity) {
        super(entity);
        this.entity = entity;
        departure = new Departure(entity);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public String ownerId() { return "driven_out"; }
    @Override public boolean active() { return stepInAction != null && phase == Phase.NONE && watchTarget() != null; }

    @Override public void finished(Action action, Outcome outcome) {
        if (action != stepInAction) return;
        stepInAction = null;
        if (stepIn == StepIn.WALKING) {
            if (outcome instanceof Outcome.Done) {
                stepInArrived = true;
            } else {
                var parent = watchParent == null ? null : level().getEntity(watchParent) instanceof YukkuriEntity p && p.isAlive() ? p : null;
                var child = watchChild == null ? null : level().getEntity(watchChild) instanceof YukkuriEntity c && c.isAlive() ? c : null;
                boolean moved = !stepInRetargeted && parent != null && child != null
                        && (stepInParentStart != null && parent.position().distanceToSqr(stepInParentStart) > .25
                                || stepInChildStart != null && child.position().distanceToSqr(stepInChildStart) > .25);
                if (moved) stepInRetargeted = true;
                else stepInFallbackReason = outcome.reason() != null
                        ? outcome.reason().name().toLowerCase(Locale.ROOT)
                        : outcome.label().toLowerCase(Locale.ROOT);
            }
        } else if (stepIn == StepIn.STEP_ASIDE && stepInAfterDone) {
            stepIn = StepIn.DONE;
        }
    }

    private ServerLevel level() { return (ServerLevel) entity.level(); }

    /** The parent who is driving it out, or null. */
    public UUID driver() { return driver; }
    public Phase phase() { return phase; }
    public Verdict verdict() { return verdict; }
    public long orderedAt() { return orderedAt; }
    public long turnedAt() { return turnedAt; }
    public long rebuffedAt() { return rebuffedAt; }
    public DepartedCue departedCue() {
        return departedCue != null && level().getGameTime() - departedCue.at() <= DEPARTED_CUE_TTL ? departedCue : null;
    }
    /** It stands in the hold of its plea or protest, before it turns to go. */
    public boolean holding() { return phase == Phase.GOING && departure.holding(); }
    /** It has already turned away to leave. */
    public boolean turned() { return phase == Phase.GOING && departure.turned(); }
    /** The pleader stands at her feet and waits for her answer. */
    public boolean pleaderAtParent() { return holding() && departure.atDriver(); }
    /** She turned it away: its plea ends (and nearby siblings perceive the rebuff cue themselves). */
    public void rebuffed(boolean shoved) {
        rebuffedAt = level().getGameTime();
        departure.rebuff(shoved);
    }
    public String activity() { return phase == Phase.GOING ? departure.activity() : null; }

    private YukkuriEntity parent() {
        return driver != null && level().getEntity(driver) instanceof YukkuriEntity p && p.isAlive() ? p : null;
    }

    /** Whether {@code pos} is outside the home range this child was permanently driven out of. */
    public boolean allowsAddress(BlockPos pos) {
        return banned == null || banned.allows(entity.level(), pos);
    }

    public void save(CompoundTag tag) {
        if (banned != null) banned.save(tag, "DrivenOutBanned");
    }

    public void load(CompoundTag tag) {
        banned = Departure.BannedRange.load(tag, "DrivenOutBanned");
    }

    /** The parent's order: it is no longer hers from here on; it leaves as soon as it stands on dry ground. */
    public void order(YukkuriEntity parent, Verdict verdict, String reason) {
        driver = parent.getUUID();
        this.verdict = verdict;
        this.reason = reason;
        phase = Phase.WAITING;
        deadline = level().getGameTime() + WINDOW;
        orderedAt = level().getGameTime();
        turnedAt = 0;
        rebuffedAt = 0;
        centre = parent.position();
        begun = false;
        GameplayLog.event(entity, "family", "driven out ordered parent={} verdict={} in_water={} distance={}",
                driver, verdict, entity.isInWaterOrBubble(), Math.round(entity.distanceTo(parent)));
    }

    private void lapse(String why) {
        GameplayLog.event(entity, "family", "driven out lapsed reason={} parent={} phase={}", why, driver, phase);
        clear();
    }

    private void clear() {
        driver = null;
        verdict = null;
        phase = Phase.NONE;
        orderedAt = 0;
        turnedAt = 0;
        rebuffedAt = 0;
        begun = false;
        departure.stop();
        SurfaceApproach.halt(entity);
    }

    private boolean available() {
        return entity.isAlive() && !entity.isNoAi() && !entity.body().dying() && !entity.isPassenger() && !entity.isInWaterOrBubble()
                && !entity.species().catchingBreath()
                && entity.onGround() && !entity.isPanicking() && !entity.isOnFire() && !entity.isCommandPlaying()
                && !entity.operations().active() && !entity.life().isSleeping() && !entity.life().hasUrgentNeed();
    }

    private boolean watchAvailable() {
        return entity.isAlive() && !entity.isNoAi() && !entity.body().dying() && !entity.isInWaterOrBubble()
                && !entity.isPanicking() && !entity.isOnFire() && !entity.isCommandPlaying()
                && !entity.operations().active() && !entity.life().isSleeping() && !entity.life().hasUrgentNeed();
    }

    /** Why the order can no longer be carried out, or null. */
    private String stale() {
        if (!entity.isAlive()) return "child_gone";
        if (level().getGameTime() > deadline) return "timeout";
        return null;
    }

    private void stopStepInMotor(String why) {
        if (stepInAction != null) {
            stepInAction = null;
            if (entity.motor().owner() == this) entity.motor().cancel(this, why);
        }
    }

    private void clearWatch() {
        stopStepInMotor("watch_cleared");
        watchParent = watchChild = null;
        watchFace = null;
        watchUntil = watchOrderBy = stepInDeadline = stepInStartedAt = pleaSpokenAt = pleaTurnExpiresAt = 0;
        stepIn = StepIn.NONE;
        sawDeparture = stepInArrived = stepInRetargeted = stepInAfterDone = stepInAsideMoved = false;
        stepInParentStart = stepInChildStart = null;
        stepInFallbackReason = null;
    }

    /** Whether this sibling is actively stepping in, holding its plea, or yielding aside after the parent's answer for {@code (parent, child)}. */
    public boolean isIntercedingFor(YukkuriEntity parent, YukkuriEntity child) {
        return phase == Phase.NONE && (stepIn == StepIn.WALKING || stepIn == StepIn.PLEADING || stepIn == StepIn.STEP_ASIDE)
                && parent != null && child != null
                && parent.getUUID().equals(watchParent) && child.getUUID().equals(watchChild)
                && entity.isAlive() && !entity.isInWaterOrBubble() && !entity.isPassenger() && !child.drivenOut().turned();
    }

    /** Whether this sibling has reached the parent, spoken its plea and held it long enough for the parent to answer. */
    public boolean isPleadingAt(YukkuriEntity parent, YukkuriEntity child) {
        return isIntercedingFor(parent, child) && stepIn == StepIn.PLEADING
                && pleaSpokenAt > 0 && level().getGameTime() - pleaSpokenAt >= PLEA_HEAR_TICKS;
    }

    /** The bold attached sibling currently pleading at {@code parent} on {@code child}'s behalf, or null. */
    public static YukkuriEntity pleadingSibling(YukkuriEntity parent, YukkuriEntity child) {
        if (parent == null || child == null || !(parent.level() instanceof ServerLevel level)) return null;
        return level.getEntitiesOfClass(YukkuriEntity.class, parent.getBoundingBox().inflate(16),
                y -> y != parent && y != child && y.isAlive() && y.drivenOut().isPleadingAt(parent, child))
                .stream().min(Comparator.comparingDouble(parent::distanceToSqr)).orElse(null);
    }

    /** The bold attached sibling currently walking in or pleading on {@code child}'s behalf, or null. */
    public static YukkuriEntity intercedingSibling(YukkuriEntity parent, YukkuriEntity child) {
        if (parent == null || child == null || !(parent.level() instanceof ServerLevel level)) return null;
        return level.getEntitiesOfClass(YukkuriEntity.class, parent.getBoundingBox().inflate(16),
                y -> y != parent && y != child && y.isAlive() && y.drivenOut().isIntercedingFor(parent, child))
                .stream().min(Comparator.comparingDouble(parent::distanceToSqr)).orElse(null);
    }

    /** Whether any sibling is actively stepping in or pleading for {@code child} before {@code parent}. */
    public static boolean intercessionActive(YukkuriEntity parent, YukkuriEntity child) {
        return intercedingSibling(parent, child) != null;
    }

    /** Reacts on this sibling's own tick after perceiving the parent's answer to its plea. */
    private void onSiblingAnswered(ParentStepInAnswer answer) {
        if (stepIn != StepIn.PLEADING) return;
        var after = SeveranceReaction.siblingAfterStepIn(answer);
        watchFace = after.face();
        stepInAfterDone = false;
        stepInAsideMoved = false;
        int clipTicks = after.clip() == null ? 0 : Math.max(40, after.clip().durationTicks());
        boolean armed = entity.showWithDeferredLine(after.clip(), clipTicks, after.face(), after.line(), FaceRules.Tier.LONG, SAY_PRIORITY, said -> {
            stepInAfterDone = true;
            entity.beat(after.beat(), said.spoken() ? after.line() : "");
            GameplayLog.event(entity, "family", "driven out sibling stepin answered answer={} tick={} event={} spoken={}",
                    answer, said.tick() < 0 ? "none" : said.tick(), after.line(), said.spoken());
        });
        if (!armed) stepInAfterDone = true;
        stepIn = StepIn.STEP_ASIDE;
        stepInDeadline = level().getGameTime() + STEPIN_ASIDE_CAP;
        stepInAction = null;
    }

    private record PerceivedCue(YukkuriEntity parent, YukkuriEntity child, long eventAt, long orderBy, boolean self, Senses.Via via) {}

    /** Pure perception check: reads only public cues on nearby parent/siblings through {@link Senses#perceives}. */
    private PerceivedCue perceiveCue() {
        if (entity.family().adult()) return null;
        var parents = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(24),
                p -> p != entity && p.isAlive() && Bonds.parentOf(p, entity));
        if (parents.isEmpty()) return null;
        for (var parent : parents) {
            var v = DomainHooks.activeVerdict(parent);
            if (v == null) continue;
            boolean self = v.child().equals(entity.getUUID());
            long last = self ? listeningVerdictAt : seenVerdictAt;
            if (v.startedAt() == last) continue;
            var via = Senses.perceives(entity, parent.getEyePosition(), null, Cue.DEPARTURE_CRY);
            if (via == null) continue;
            if (self) return new PerceivedCue(parent, entity, v.startedAt(), v.startedAt() + v.beatTicks() + 20, true, via);
            if (level().getEntity(v.child()) instanceof YukkuriEntity c && c.isAlive())
                return new PerceivedCue(parent, c, v.startedAt(), v.startedAt() + v.beatTicks() + 20, false, via);
        }
        if (watchChild != null) return null;
        for (var parent : parents) {
            for (var c : level().getEntitiesOfClass(YukkuriEntity.class, parent.getBoundingBox().inflate(24),
                    y -> y != entity && y != parent && y.isAlive() && y.drivenOut().phase() != Phase.NONE
                            && parent.getUUID().equals(y.drivenOut().driver())
                            && y.drivenOut().orderedAt() > 0 && y.drivenOut().orderedAt() != seenVerdictAt)) {
                var via = Senses.perceives(entity, c.getEyePosition(), null, Cue.DEPARTURE_CRY);
                if (via != null) return new PerceivedCue(parent, c, c.drivenOut().orderedAt(), c.drivenOut().orderedAt() + WATCH_CAP, false, via);
            }
        }
        return null;
    }

    private boolean listeningValid() {
        if (listeningParent == null || phase != Phase.NONE) return false;
        if (!(level().getEntity(listeningParent) instanceof YukkuriEntity p && p.isAlive())) return false;
        var v = DomainHooks.activeVerdict(p);
        return v != null && v.child().equals(entity.getUUID()) && v.startedAt() == listeningVerdictAt;
    }

    private boolean unseenDeparture(YukkuriEntity child) {
        var cue = child.drivenOut().departedCue();
        return cue != null && watchParent != null && watchParent.equals(cue.parent())
                && watchChild != null && watchChild.equals(cue.child()) && cue.at() != seenDepartedAt;
    }

    /** Read-only check of whether this sibling still has a valid watch target (never mutates). */
    private boolean watchTargetValid() {
        if (watchChild == null || watchParent == null) return false;
        long now = level().getGameTime();
        var child = level().getEntity(watchChild) instanceof YukkuriEntity c && c.isAlive() ? c : null;
        if (child != null && unseenDeparture(child)) return true;
        if (now > watchUntil) return false;
        var parent = level().getEntity(watchParent) instanceof YukkuriEntity p && p.isAlive() ? p : null;
        if (parent == null || child == null || entity.distanceToSqr(child) > 24 * 24) return false;
        return !(now > watchOrderBy && child.drivenOut().phase() == Phase.NONE);
    }

    private YukkuriEntity watchTarget() {
        if (!watchTargetValid()) { clearWatch(); return null; }
        return level().getEntity(watchChild) instanceof YukkuriEntity c && c.isAlive() ? c : null;
    }

    private boolean witnessCaresUrgently() {
        var t = entity.life().personality().temperament();
        return SeveranceReaction.siblingStepsIn(t) || t.is(Temperament.Gate.ATTACHED);
    }

    /** Pure admission check: orders are URGENT; witness reactions read public cues via Senses and choose their own tier. */
    @Override protected boolean eligible() {
        if (phase != Phase.NONE && stale() == null && available()) return true;
        if (!watchAvailable()) return false;
        if (listeningValid() || watchTargetValid()) return true;
        var cue = perceiveCue();
        return cue != null && (!cue.self() || available());
    }

    @Override protected List<Desire> wants() {
        var held = entity.drive().held();
        if (held != null && held.executor() == this && eligible()) {
            if (phase != Phase.NONE && stale() == null && !"driven_out".equals(held.desire().intentId())) {
                return List.of(Desire.offer("family", "driven_out", driver, 96, 0, Tier.URGENT,
                        () -> List.of(entity.blockPosition()), () -> "phase=" + phase + " verdict=" + verdict));
            }
            return List.of(held.desire());
        }
        if (phase != Phase.NONE && stale() == null && available()) {
            return List.of(Desire.offer("family", "driven_out", driver, 96, 0, Tier.URGENT,
                    () -> List.of(entity.blockPosition()), () -> "phase=" + phase + " verdict=" + verdict));
        }
        if (!watchAvailable()) return List.of();
        if (listeningValid()) {
            return List.of(Desire.offer("family", "listen_verdict", listeningParent, 95, 0, Tier.URGENT,
                    () -> List.of(entity.blockPosition()), () -> "listen=" + listeningParent));
        }
        if (watchTargetValid()) {
            boolean urgent = witnessCaresUrgently();
            return List.of(Desire.offer("family", "watch_severance", watchChild, urgent ? 90 : 60, 0,
                    urgent ? Tier.URGENT : Tier.ORDINARY,
                    () -> List.of(entity.blockPosition()), () -> "watch=" + watchChild));
        }
        var cue = perceiveCue();
        if (cue == null) return List.of();
        if (cue.self()) {
            if (!available()) return List.of();
            return List.of(Desire.offer("family", "listen_verdict", cue.parent().getUUID(), 95, 0, Tier.URGENT,
                    () -> List.of(entity.blockPosition()), () -> "listen=" + cue.parent().getUUID()));
        }
        boolean urgent = witnessCaresUrgently();
        return List.of(Desire.offer("family", "watch_severance", cue.child().getUUID(), urgent ? 90 : 60, 0,
                urgent ? Tier.URGENT : Tier.ORDINARY,
                () -> List.of(entity.blockPosition()), () -> "watch=" + cue.child().getUUID()));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (phase == Phase.NONE) {
            if ("listen_verdict".equals(offer.desire().intentId())) {
                var cue = perceiveCue();
                if (cue == null || !cue.self() || !available()) return listeningValid();
                listeningParent = cue.parent().getUUID();
                listeningVerdictAt = cue.eventAt();
                var ct = entity.life().personality().temperament();
                String listen = SeveranceReaction.childListenFace(ct, ct.is(Temperament.Gate.PROTESTS_EXILE), Ousting.answer(ct));
                entity.getLookControl().setLookAt(cue.parent(), 30, 30);
                entity.forceReaction(listen, "", FaceRules.Tier.MEDIUM);
                return true;
            }
            SurfaceApproach.halt(entity);
            if (!watchTargetValid()) {
                var cue = perceiveCue();
                if (cue == null || cue.self()) return false;
                startWatch(cue);
            }
            return watchTargetValid();
        }
        listeningParent = null;
        clearWatch();
        phase = Phase.GOING;
        var terms = terms();
        if (begun) departure.resume(terms);
        else {
            begun = true;
            deadline = level().getGameTime() + BUDGET;
            departure.begin(terms);
            var parent = parent();
            GameplayLog.event(entity, "family", "driven out begins parent={} verdict={} distance={} answer={} pleads={} lookBacks={}",
                    driver, verdict, parent == null ? -1 : Math.round(entity.distanceTo(parent)), departure.answer(), departure.pleads(),
                    departure.lookBacks());
        }
        return true;
    }

    private void startWatch(PerceivedCue cue) {
        long now = level().getGameTime();
        var parent = cue.parent();
        var child = cue.child();
        var t = entity.life().personality().temperament();
        var stance = SeveranceReaction.siblingStance(t);
        watchParent = parent.getUUID();
        watchChild = child.getUUID();
        watchOrderBy = cue.orderBy();
        watchUntil = cue.orderBy() + WATCH_CAP;
        watchFace = stance.verdictFace();
        seenVerdictAt = cue.eventAt();
        sawDeparture = false;
        entity.getLookControl().setLookAt(parent, 30, 30);
        entity.forceReaction(stance.verdictFace(), "", FaceRules.Tier.LONG);
        entity.beat("sibling_verdict", "");
        GameplayLog.event(entity, "family", "driven out sibling witnessed verdict child={} stance={} via={}",
                child.getUUID(), stance, cue.via().name());
        if (SeveranceReaction.siblingStepsIn(t)) {
            if (entity.isPassenger()) {
                GameplayLog.event(entity, "family", "driven out sibling stepin skipped child={} reason=aboard", child.getUUID());
            } else if (stepIn == StepIn.NONE && !entity.isPanicking() && !entity.operations().active()
                    && !entity.life().hasUrgentNeed() && intercedingSibling(parent, child) == null) {
                beginStepIn(parent, child, now);
            }
        }
    }

    @Override public boolean stillValid() {
        if (phase == Phase.GOING) return stale() == null && available();
        if (phase != Phase.NONE) return false;
        if (listeningParent != null) return available() && listeningValid();
        return watchAvailable() && watchTargetValid();
    }

    @Override public ExecutorGate.Step advance() {
        if (phase == Phase.GOING) {
            String why = stale();
            if (why != null) { lapse(why); return ExecutorGate.Step.FAILED; }
        }
        stepGoal();
        return ExecutorGate.Step.RUNNING;
    }

    @Override public void end(String why) {
        haltGoal();
    }

    private Departure.Terms terms() {
        return new Departure.Terms("family", "driven out", centre, RANGE, parent(), driver, 1f, false, true, true, true, null,
                answer -> turnedAt = level().getGameTime(), () -> intercessionActive(parent(), entity));
    }

    private void beginStepIn(YukkuriEntity parent, YukkuriEntity child, long now) {
        stepIn = StepIn.WALKING;
        watchFace = "teary_frown";
        stepInStartedAt = now;
        pleaSpokenAt = pleaTurnExpiresAt = 0;
        stepInArrived = stepInRetargeted = stepInAfterDone = stepInAsideMoved = false;
        stepInFallbackReason = null;
        stepInParentStart = parent.position();
        stepInChildStart = child.position();
        GameplayLog.event(entity, "family", "driven out sibling stepin start child={} parent={} distance={}",
                child.getUUID(), parent.getUUID(), Math.round(entity.distanceTo(parent) * 100) / 100.0);
    }

    private void endStepIn(String why) {
        stopStepInMotor("stepin_" + why);
        stepInFallbackReason = null;
        stepInArrived = false;
        if (stepIn != StepIn.DONE && stepIn != StepIn.NONE) {
            GameplayLog.event(entity, "family", "driven out sibling stepin fallback child={} reason={} phase={}", watchChild, why, stepIn);
        }
        stepIn = StepIn.DONE;
        var stance = SeveranceReaction.siblingStance(entity.life().personality().temperament());
        watchFace = stance.rebuffFace();
    }

    private void observeChildCues(YukkuriEntity child) {
        var t = entity.life().personality().temperament();
        var stance = SeveranceReaction.siblingStance(t);
        var departed = child.drivenOut().departedCue();
        if (departed != null && watchParent != null && watchParent.equals(departed.parent())
                && watchChild != null && watchChild.equals(departed.child()) && departed.at() != seenDepartedAt) {
            seenDepartedAt = departed.at();
            boolean witnessed = sawDeparture;
            clearWatch();
            if (witnessed) {
                if (stance.partsWithGrief(t)) {
                    Departure.parting(entity, child);
                    GameplayLog.event(entity, "family", "driven out sibling parts child={} stance={}", child.getUUID(), stance);
                } else {
                    entity.forceReaction(stance.detachedAfterFace(), "", FaceRules.Tier.MEDIUM);
                    entity.beat("sibling_part_detached", "");
                    GameplayLog.event(entity, "family", "driven out sibling detached child={} stance={}", child.getUUID(), stance);
                }
            }
            return;
        }
        long rebuff = child.drivenOut().rebuffedAt();
        if (rebuff > 0 && rebuff != seenRebuffAt && Senses.perceives(entity, child.getEyePosition(), null, Cue.DEPARTURE_CRY) != null) {
            seenRebuffAt = rebuff;
            watchFace = stance.rebuffFace();
            entity.getLookControl().setLookAt(child, 30, 30);
            entity.forceReaction(stance.rebuffFace(), "", FaceRules.Tier.LONG);
            entity.beat("sibling_rebuff", "");
        }
        long turned = child.drivenOut().turnedAt();
        if (turned > 0 && turned != seenTurnAt) {
            seenTurnAt = turned;
            var via = Senses.perceives(entity, child.getEyePosition(), null, Cue.DEPARTURE_CRY);
            if (via == null) {
                seenMissedTurnAt = turned;
                String missed = entity.distanceToSqr(child) > SIBLING_SIGHT * SIBLING_SIGHT ? "out_of_range" : "not_perceived";
                GameplayLog.event(entity, "family", "driven out sibling missed departure child={} reason={}", child.getUUID(), missed);
            } else {
                sawDeparture = true;
                watchFace = stance.turnFace();
                var kin = SpeciesLife.siblingKin(entity, child);
                String face = stance.turnFace(), line = stance.turnLine(kin);
                YukkuriAction clip = stance.turnClip();
                int clipTicks = clip == null ? 0 : Math.max(40, clip.durationTicks());
                entity.getLookControl().setLookAt(child, 30, 30);
                // Its line follows the one leaving on the shared speech clock (the turn's own line would otherwise swallow it).
                entity.showWithDeferredLine(clip, clipTicks, face, line, FaceRules.Tier.LONG, SAY_PRIORITY, said -> {
                    entity.beat("sibling_cry", said.spoken() ? line : "");
                    GameplayLog.event(entity, "family", "driven out sibling cry tick={} event={} stance={} holdEnd={} spoken={}",
                            said.tick() < 0 ? "none" : said.tick(), line, stance, said.holdEnd(), said.spoken());
                });
                GameplayLog.event(entity, "family", "driven out sibling cries child={} via={} stance={} kin={}", child.getUUID(), via.name(), stance, kin);
            }
        }
    }

    private void stepGoal() {
        if (phase == Phase.NONE) {
            if (listeningParent != null) {
                if (level().getEntity(listeningParent) instanceof YukkuriEntity p && p.isAlive()) {
                    SurfaceApproach.stopWalking(entity);
                    entity.getLookControl().setLookAt(p, 30, 30);
                }
                return;
            }
            var target = watchTarget();
            if (target == null) return;
            observeChildCues(target);
            if (watchChild == null) return;
            if (stepIn != StepIn.NONE && stepIn != StepIn.DONE) {
                tickStepIn(target);
                return;
            }
            SurfaceApproach.stopWalking(entity);
            entity.getLookControl().setLookAt(target, 30, 30);
            // One stance for the whole severance, topped up as its hold lapses: an ordinary beat, so the child's turn and the sibling's
            // own reaction (a clip or a LONG beat) still replace it, and no bound hold can swallow them.
            if (watchFace != null) entity.showReaction(watchFace, "", FaceRules.Tier.MEDIUM);
            return;
        }
        // A terminal tick can end the order before the selector clears this goal.
        if (phase != Phase.GOING) return;
        switch (departure.tick()) {
            case RUNNING -> {}
            case FAILED -> {
                String failure = departure.failure();
                lapse("walk_" + failure);
            }
            case OUT -> {
                var parent = parent();
                double distance = parent == null ? GONE_FAR : entity.distanceTo(parent);
                boolean seen = parent != null && parent.hasLineOfSight(entity);
                if (distance >= GONE_FAR || distance >= GONE_NEAR && !seen) departed(parent, distance, seen);
                else departure.extend(3);
            }
        }
    }

    /** Truly gone: now the tie is cut (even if the parent is unloaded or dead), the old range is banned permanently, the child is a stray,
     *  and publishes its own departed cue so watching siblings perceive it on their own tick. */
    private void departed(YukkuriEntity parent, double distance, boolean seen) {
        GameplayLog.event(entity, "family", "driven out departed parent={} verdict={} distance={} sight={} answer={}",
                driver, verdict, Math.round(distance * 10) / 10.0, seen, departure.answer());
        banned = new Departure.BannedRange(GlobalPos.of(level().dimension(), BlockPos.containing(centre)), GONE_FAR);
        departedCue = new DepartedCue(driver, entity.getUUID(), level().getGameTime());
        Departure.parted(level(), driver, parent, entity, verdict, reason);
        entity.habitat().release();
        entity.life().releaseHome();
        entity.settlement().exile();
        departure.feltLoss();
        clear();
        entity.habitat().seekHomeNow();
    }

    /** Drives the bold attached sibling's step-in plea through the shared motor (Walk + yield), with a fallback at every step. */
    private void tickStepIn(YukkuriEntity child) {
        long now = level().getGameTime();
        var parent = watchParent == null ? null : level().getEntity(watchParent) instanceof YukkuriEntity p && p.isAlive() ? p : null;
        if (parent == null || child.drivenOut().turned()) {
            endStepIn(parent == null ? "parent_gone" : "child_turned");
            return;
        }
        if (stepIn == StepIn.WALKING) {
            if (stepInFallbackReason != null) { endStepIn(stepInFallbackReason); return; }
            if (child.isInWaterOrBubble() || child.species().catchingBreath() || !parent.onGround()) {
                SurfaceApproach.stopWalking(entity);
                entity.getLookControl().setLookAt(parent, 30, 30);
                if (watchFace != null) entity.showReaction(watchFace, "", FaceRules.Tier.MEDIUM);
                return;
            }
            if (stepInArrived) {
                stepInArrived = false;
                if (ContactGeometry.inMouthReach(parent, entity)) enterPleading(parent, now);
                else endStepIn("short_of_parent");
                return;
            }
            if (stepInAction != null && ContactGeometry.inMouthReach(parent, entity)
                    && (onChildSide(entity.position(), parent.position(), child.position()) || entity.getNavigation().isDone())) {
                stopStepInMotor("in_reach");
                enterPleading(parent, now);
                return;
            }
            if (stepInAction == null) {
                if (ContactGeometry.inMouthReach(parent, entity) && onChildSide(entity.position(), parent.position(), child.position())) {
                    enterPleading(parent, now);
                    return;
                }
                var stand = betweenStand(entity, parent, child);
                if (stand == null) {
                    // Water or her moored hat takes every place right before her: one already between the two pleads from where it stands.
                    if (inCorridor(entity.position(), parent.position(), child.position())) enterPleading(parent, now);
                    else endStepIn("no_stand");
                    return;
                }
                stepInParentStart = parent.position();
                stepInChildStart = child.position();
                var walk = Walk.stand(stand, 1.0, Walk.STAND_ARRIVED);
                if (!entity.motor().run(this, walk)) { endStepIn("walk_refused"); return; }
                stepInAction = walk;
            }
            if (watchFace != null) entity.showReaction(watchFace, "", FaceRules.Tier.MEDIUM);
            return;
        }
        if (stepIn == StepIn.PLEADING) {
            SurfaceApproach.stopWalking(entity);
            entity.getLookControl().setLookAt(parent, 30, 30);
            var ans = DomainHooks.siblingAnswer(parent);
            if (ans != null && entity.getUUID().equals(ans.sibling()) && ans.at() >= stepInStartedAt) {
                onSiblingAnswered(ans.answer());
                return;
            }
            if (now > stepInDeadline) { endStepIn("plea_timeout"); return; }
            if (pleaSpokenAt == 0) {
                if (pleaTurnExpiresAt == 0) pleaTurnExpiresAt = now + SpeechTurn.MAX_WAIT;
                if (entity.quiet() && !entity.speechTurn(pleaTurnExpiresAt).defer()) {
                    pleaTurnExpiresAt = 0;
                    var t = entity.life().personality().temperament();
                    var beat = SeveranceReaction.siblingStepInPlea(t);
                    watchFace = beat.face();
                    entity.forceReaction(beat.clip(), beat.face(), "", FaceRules.Tier.LONG);
                    var kin = SpeciesLife.siblingKin(entity, child);
                    String line = SpeechAddress.sibling(beat.line(), kin);
                    boolean spoken = entity.speakCue(line, SeveranceReaction.speechStyle(t), SAY_PRIORITY);
                    entity.beat(beat.beat(), spoken ? line : "");
                    pleaSpokenAt = now;
                    stepInDeadline = now + STEPIN_PLEA_CAP;
                    GameplayLog.event(entity, "family", "driven out sibling stepped in child={} parent={} distance={} clip={} spoken={} kin={}",
                            child.getUUID(), parent.getUUID(), Math.round(entity.distanceTo(parent) * 100) / 100.0, beat.clip().id(), spoken, kin);
                } else if (watchFace != null) {
                    entity.showReaction(watchFace, "", FaceRules.Tier.MEDIUM);
                }
            } else if (watchFace != null) {
                entity.showReaction(watchFace, "", FaceRules.Tier.MEDIUM);
            }
            return;
        }
        if (stepIn == StepIn.STEP_ASIDE) {
            if (now > stepInDeadline) {
                stopStepInMotor("step_aside_timeout");
                stepIn = StepIn.DONE;
                return;
            }
            if (stepInAction == null && !stepInAsideMoved) {
                stepInAsideMoved = true;
                if (inCorridor(entity.position(), parent.position(), child.position())) {
                    var stand = asideStand(entity, parent, child);
                    if (stand != null) {
                        var walk = Walk.stand(stand, 1.0, Walk.STAND_ARRIVED);
                        if (entity.motor().run(this, walk)) stepInAction = walk;
                    }
                }
            }
            if (stepInAction == null && stepInAsideMoved && stepInAfterDone) {
                stepIn = StepIn.DONE;
                return;
            }
            if (stepInAction == null) {
                SurfaceApproach.stopWalking(entity);
                entity.getLookControl().setLookAt(parent, 30, 30);
            }
            if (watchFace != null) entity.showReaction(watchFace, "", FaceRules.Tier.MEDIUM);
        }
    }

    private void enterPleading(YukkuriEntity parent, long now) {
        SurfaceApproach.stopWalking(entity);
        SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), parent.position()));
        entity.getLookControl().setLookAt(parent, 30, 30);
        stepIn = StepIn.PLEADING;
        watchFace = SeveranceReaction.siblingStepInPlea(entity.life().personality().temperament()).face();
        pleaSpokenAt = 0;
        stepInDeadline = now + STEPIN_PLEA_CAP;
    }

    private static boolean onChildSide(Vec3 pos, Vec3 parentPos, Vec3 childPos) {
        Vec3 toChild = childPos.subtract(parentPos).multiply(1, 0, 1);
        if (toChild.lengthSqr() < 1e-4) return true;
        return pos.subtract(parentPos).multiply(1, 0, 1).dot(toChild) > 0;
    }

    private static boolean inCorridor(Vec3 pos, Vec3 parentPos, Vec3 childPos) {
        Vec3 ab = childPos.subtract(parentPos).multiply(1, 0, 1);
        double len = ab.length();
        if (len < 1e-4) return false;
        Vec3 u = ab.scale(1 / len);
        Vec3 ap = pos.subtract(parentPos).multiply(1, 0, 1);
        double proj = ap.dot(u);
        if (proj < 0 || proj > len) return false;
        double perp = ap.subtract(u.scale(proj)).length();
        return perp < .75;
    }

    private static Vec3 validStepInStand(YukkuriEntity sibling, YukkuriEntity parent, Vec3 raw, boolean dryBank) {
        var at = SurfaceApproach.floor(sibling, raw);
        if (at == null || !SurfaceApproach.stands(sibling, at)
                || dryBank && !SurfaceApproach.hasDryBankBuffer(sibling, at, sibling.getMaxFallDistance())
                || !ContactGeometry.inMouthReach(sibling, at, parent)
                || !SurfaceApproach.roomAt(sibling, at, parent)
                || !SurfaceApproach.canApproach(sibling, at)) return null;
        return at;
    }

    /** Picks a reachable dry stand between {@code parent} and {@code child} within mouth reach of {@code parent}, falling back to
     *  front-shield angles or the nearest clear stand beside {@code parent}; prefers the extra dry-bank buffer when one exists. */
    private static Vec3 betweenStand(YukkuriEntity sibling, YukkuriEntity parent, YukkuriEntity child) {
        var buffered = betweenStand(sibling, parent, child, true);
        return buffered != null ? buffered : betweenStand(sibling, parent, child, false);
    }

    private static Vec3 betweenStand(YukkuriEntity sibling, YukkuriEntity parent, YukkuriEntity child, boolean dryBank) {
        Vec3 p = parent.position(), c = child.position();
        Vec3 delta = c.subtract(p).multiply(1, 0, 1);
        double dist = delta.length();
        Vec3 u = dist > 1e-4 ? delta.scale(1 / dist) : Vec3.directionFromRotation(0, parent.getYRot()).multiply(1, 0, 1).normalize();
        double minParent = (parent.getBbWidth() + sibling.getBbWidth()) * .5 + .12;
        double minChild = (child.getBbWidth() + sibling.getBbWidth()) * .5 + .12;
        if (dist >= minParent + minChild) {
            double mid = Math.clamp(dist * .5, minParent, Math.min(dist - minChild, minParent + .20));
            var hit = validStepInStand(sibling, parent, p.add(u.scale(mid)), dryBank);
            if (hit != null) return hit;
        }
        var front = validStepInStand(sibling, parent, p.add(u.scale(minParent)), dryBank);
        if (front != null) return front;
        for (double deg : SHIELD_ANGLES) {
            Vec3 dir = u.yRot((float) Math.toRadians(deg));
            var hit = validStepInStand(sibling, parent, p.add(dir.scale(minParent + .04)), dryBank);
            if (hit != null) return hit;
        }
        return SurfaceApproach.beside(sibling, parent, minParent, ContactGeometry.GRAB_HEIGHT, Double.POSITIVE_INFINITY,
                at -> (!dryBank || SurfaceApproach.hasDryBankBuffer(sibling, at, sibling.getMaxFallDistance()))
                        && ContactGeometry.inMouthReach(sibling, at, parent) && SurfaceApproach.roomAt(sibling, at, parent));
    }

    /** Picks a reachable dry stand off the {@code parent -> child} line so the driven child has a clear path to step up. */
    private static Vec3 asideStand(YukkuriEntity sibling, YukkuriEntity parent, YukkuriEntity child) {
        Vec3 p = parent.position(), c = child.position();
        Vec3 delta = c.subtract(p).multiply(1, 0, 1);
        Vec3 u = delta.lengthSqr() > 1e-4 ? delta.normalize() : Vec3.directionFromRotation(0, parent.getYRot()).multiply(1, 0, 1).normalize();
        Vec3 right = new Vec3(-u.z, 0, u.x);
        double sideSign = sibling.position().subtract(p).multiply(1, 0, 1).dot(right) >= 0 ? 1 : -1;
        double offset = (parent.getBbWidth() + sibling.getBbWidth()) * .5 + .6;
        for (double sign : new double[]{sideSign, -sideSign}) {
            Vec3 raw = p.add(right.scale(sign * offset)).add(u.scale(.25));
            var at = SurfaceApproach.floor(sibling, raw);
            if (at != null && SurfaceApproach.stands(sibling, at)
                    && SurfaceApproach.hasDryBankBuffer(sibling, at, sibling.getMaxFallDistance())
                    && SurfaceApproach.roomAt(sibling, at, parent) && SurfaceApproach.canApproach(sibling, at)) return at;
        }
        return null;
    }

    /** Diagnostic-only self-check: records when this sibling was out of range/perception for a sibling's departure cry. */
    void observeMissedDeparture() {
        if (phase != Phase.NONE || watchChild != null || entity.family().adult()) return;
        for (var parent : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(32),
                p -> p != entity && p.isAlive() && Bonds.parentOf(p, entity))) {
            for (var c : level().getEntitiesOfClass(YukkuriEntity.class, parent.getBoundingBox().inflate(24),
                    y -> y != entity && y != parent && y.isAlive() && y.drivenOut().turnedAt() > 0
                            && parent.getUUID().equals(y.drivenOut().driver())
                            && y.drivenOut().turnedAt() != seenMissedTurnAt)) {
                long turned = c.drivenOut().turnedAt();
                if (Senses.perceives(entity, c.getEyePosition(), null, Cue.DEPARTURE_CRY) != null) continue;
                seenMissedTurnAt = turned;
                String missed = entity.distanceToSqr(c) > SIBLING_SIGHT * SIBLING_SIGHT ? "out_of_range" : "not_perceived";
                GameplayLog.event(entity, "family", "driven out sibling missed departure child={} reason={}", c.getUUID(), missed);
            }
        }
    }

    private void haltGoal() {
        boolean breathPause = phase == Phase.NONE && stepIn == StepIn.WALKING && entity.species().catchingBreath();
        stopStepInMotor(breathPause ? "catching_breath" : "driven_out_stop");
        if (!breathPause && phase == Phase.NONE && stepIn != StepIn.NONE && stepIn != StepIn.DONE) {
            GameplayLog.event(entity, "family", "driven out sibling stepin fallback child={} reason=interrupted phase={}", watchChild, stepIn);
            stepIn = StepIn.DONE;
        }
        departure.stop();
        SurfaceApproach.halt(entity);
        if (phase == Phase.GOING) phase = Phase.WAITING;
        else if (listeningParent != null) listeningParent = null;
        else if (watchTarget() == null) clearWatch();
    }
}
