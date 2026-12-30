package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.component.SyncSlot;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.Buoyancy;
import io.github.longshou.mcyukkuri.motor.geom.DrivenStride;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.StatusEvents;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The MOTOR component: exactly one action drives a body at a time and every request to move goes through it. Server only, never saved, never driven by a passive clock. */
public final class BodyDriver {
    public final DrivenStride stride = new DrivenStride();

    public void propulsion(double dx, double dy, double dz, double fullStroke) {
        waitingOnFootAt = -1;
        stride.drive(body.species().sprintRequested() ? body.tickCount : -1, dx, dy, dz, fullStroke);
    }

    /** Current action's id, start tick and displacement source; one display snapshot, empty when idle. */
    public static final SyncSlot<CompoundTag> MOTOR_ACTION = new SyncSlot<>(EntityDataSerializers.COMPOUND_TAG, CompoundTag::new);
    /** 0 Free, 1 Airborne, 2 OnHost, 3 Held. */
    public static final SyncSlot<Byte> ATTACH_KIND = new SyncSlot<>(EntityDataSerializers.BYTE, () -> (byte) 0);

    /** Ticks between two {@code [action] refused} lines for the same entity and reason. */
    private static final int REFUSED_WINDOW = 200;

    private static final ThreadLocal<Boolean> DECIDING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private final YukkuriEntity body;
    private final BlockPos.MutableBlockPos buoyancySample = new BlockPos.MutableBlockPos();
    public final BodyContact contact;
    /** Whether this body is free to step aside for another (not in paired contact, care, comfort, grip, pin or operation). */
    public boolean stepsAside() { return contact.free(); }
    /** Last tick's own turn (degrees) that swings the body on, none after a turn its action planned ({@link Motor#face}); and the ticks in
     *  which the body stepped somewhere and was turned by its action ({@link Motor#bodyTurn}). */
    float spin;
    boolean planned;
    int steppedAt = -1, facedAt = -1, goalTurnedAt = -21, waitingOnFootAt = -1;
    /** Whether this body's yaw was explicitly turned on the current tick. */
    public boolean facedThisTick() { return facedAt == body.tickCount; }
    /** Whether a goal turned this body's yaw within the last second (so yielding address turns stand down instead of fighting it). */
    public boolean goalTurnedRecently() { return body.tickCount - goalTurnedAt <= 20; }
    /** Whether ground move control actively stepped this body within the last two ticks. */
    public boolean steppedRecently() { return steppedAt >= 0 && body.tickCount - steppedAt <= 2; }
    /** Whether this body is standing still in a passage/doorway wait rather than actively walking. */
    public boolean waitingOnFoot() { return waitingOnFootAt >= 0 && body.tickCount - waitingOnFootAt <= 2; }
    private YukkuriEntity leavingPartner;
    private long separationUntil;
    private Action current;
    private MotorOwner owner;
    private Outcome last, refusal;
    /** The action that produced {@link #last}: its own check refused it, or it ended running. */
    private String lastAction;
    private String lastLoggedAction;
    private Vec3 lastLoggedVelocity;
    /** The pose the last ended action showed on its final tick, and that tick (see {@link #endedPose()}). */
    private MotionPose endedPose = MotionPose.NONE;
    private long endedPoseTick = Long.MIN_VALUE;
    /** The exact request, reason and body owner from the latest refused run call. */
    public record StartRefusal(MotorOwner requester, Action action, String reason, String owner) {}
    private StartRefusal startRefusal;
    private long lastTick;
    private double bestMetric = Double.POSITIVE_INFINITY;
    private double currentMetric = Double.NaN;
    private long windowStart;
    private boolean interrupted, refusedBusy;
    private String interruptedWhy = "";
    private String settled = "";
    private byte attachKind = -1;
    /** The action a startle holds still ({@link #flinch}) and the flinch's first and last tick. */
    private Action flinched;
    private long flinchStart, flinchEnd;

    public BodyDriver(YukkuriEntity body) {
        this.body = body;
        contact = new BodyContact(body);
    }

    /** Where the last charged jump that fell short took off, and the strength the body had before it. */
    private Vec3 missedFrom;
    private float missedEnergy;

    public void missedLeap(Vec3 from, float energyBefore) {
        missedFrom = from;
        missedEnergy = energyBefore;
    }

    /** A jump from here just failed: another try needs another spot, or the strength of the first back. */
    public boolean leapSpent(Vec3 from, float energy) {
        return missedFrom != null && missedFrom.distanceTo(from) < 1.5 && energy < missedEnergy;
    }

    void separatingFrom(YukkuriEntity partner, long until) {
        leavingPartner = partner;
        separationUntil = until;
    }

    Vec3 departureStep(Vec3 motion) {
        if (leavingPartner == null) return motion;
        if (body.level().getGameTime() >= separationUntil || !leavingPartner.isAlive() || leavingPartner.isPassenger()) {
            leavingPartner = null;
            return motion;
        }
        return motion.horizontalDistanceSqr() == 0 ? motion : Motor.departureStep(body, leavingPartner, motion);
    }

    /** True while {@code YukkuriEntity.aiStep} runs the goal decisions and the travel pass; {@link #run} refuses outside it, so a passive clock or a callback cannot start an action. */
    public static boolean deciding() { return DECIDING.get(); }

    public static void deciding(boolean on) { DECIDING.set(on); }

    /** Asks for {@code action} to become the body's action: true when accepted and started, refused while an uninterruptible action or an active owner's action holds it. */
    public boolean run(MotorOwner candidate, Action action) {
        refusal = null;
        startRefusal = null;
        refusedBusy = false;
        if (action == null || candidate == null || body.level().isClientSide) return false;
        if (!deciding()) {
            Motor.warn(body, "action refused id={} owner={} reason=not_deciding", action.id(), candidate.ownerId());
            return false;
        }
        Feasibility feasibility = action.check(body);
        if (feasibility != null && !feasibility.ok()) {
            last = refusal = Outcome.of(feasibility.reason(), feasibility.shortfall(), feasibility.detail());
            lastAction = action.id();
            lastTick = now();
            refused(candidate, action, "infeasible:" + feasibility.reason());
            return false;
        }
        if (current != null) {
            boolean sameOwner = candidate.ownerId() != null && candidate.ownerId().equals(owner.ownerId());
            if (!current.interruptible() && !(action.blow() && current.tipped() > 0)) {
                refusedBusy = true;
                refused(candidate, action, "not_interruptible");
                return false;
            }
            if (!sameOwner && owner.active() && !owner.yields()) {
                refusedBusy = current.brief();
                refused(candidate, action, "owner_active");
                return false;
            }
            abortNow("replaced");
        }
        start(action, candidate);
        return true;
    }

    /** Ends the current action at the owner's request, keeping the physical state; an uninterruptible stretch finishes first. A real Done result survives cancellation. */
    public void cancel(MotorOwner candidate, String why) {
        if (current == null || owner == null || candidate == null) return;
        if (candidate.ownerId() == null || !candidate.ownerId().equals(owner.ownerId())) return;
        stop(why == null ? "cancelled" : why);
    }

    /** Ends a running {@link Walk} cleanly as {@link Outcome.Done} when its caller's arrival fact became true; non-walk actions still cancel. */
    public void complete(MotorOwner candidate, String detail) {
        if (current == null || owner == null || candidate == null) return;
        if (candidate.ownerId() == null || !candidate.ownerId().equals(owner.ownerId())) return;
        if (current.interruptible() && current instanceof Walk) {
            finish(new Outcome.Done(detail == null || detail.isEmpty() ? "reached" : detail));
            return;
        }
        stop(detail == null ? "reached" : detail);
    }

    /** An active owner other than {@code ownerId} holds the body with its action: {@link #run} would refuse an action of {@code ownerId}. */
    public boolean heldByOther(String ownerId) {
        return current != null && owner != null && !ownerId.equals(owner.ownerId()) && owner.active() && !owner.yields();
    }

    /** The latest {@link #run} was refused only because the current action is in an uninterruptible stretch: try again after it. */
    public boolean refusedBusy() { return refusedBusy; }

    public Action current() { return current; }

    /** Ticks until the body stands level again ({@link Action#tipped}); 0 while it does. */
    public int tipped() { return current == null ? 0 : current.tipped(); }

    /** Read-only trace view of the running action's own progress watchdog. */
    public record ActionTrace(String id, String owner, double metric, int window) {}
    public ActionTrace actionTrace() {
        return current == null ? null : new ActionTrace(current.id(), owner.ownerId(), currentMetric, current.progressWindow());
    }

    public Outcome last() { return last; }

    /** The id of the action behind {@link #last()}, or null before any action has ended or been refused by its own check. */
    public String lastAction() { return lastAction; }

    /** The pose the action that ended this tick showed on its final tick (empty when none ended this tick): a body between two
     *  steps keeps the step it just finished through the completion frame, instead of dropping to its seat or idle pose for one tick. */
    public MotionPose endedPose() { return now() == endedPoseTick ? endedPose : MotionPose.NONE; }

    /** Why the latest {@link #run} call refused its action by the action's own check, or null (accepted, or refused by the acceptance rules, which name no reason of the action's). */
    public Outcome refusal() { return refusal; }

    public StartRefusal startRefusal() { return startRefusal; }

    public long lastTick() { return lastTick; }

    public MotorOwner owner() { return owner; }

    /** The action's tick, run from {@code YukkuriEntity.travel} before vanilla integrates anything; the water's lift is added here afterwards, for every body in water. */
    public TravelMode tickTravel(Vec3 input) {
        if (body.level().isClientSide) return TravelMode.PASS;
        TravelMode mode = current == null ? fall() : drive();
        if (mode == TravelMode.PASS && body.isAlive() && body.inHostileWater() && !body.predatorFlying()) buoy();
        if (StatusEvents.trace()) {
            String action = current == null ? "none" : current.id();
            Vec3 velocity = body.getDeltaMovement();
            if (!"none".equals(action) || !action.equals(lastLoggedAction) || !velocity.equals(lastLoggedVelocity)) {
                lastLoggedAction = action;
                lastLoggedVelocity = velocity;
                GameplayLog.event(body, "move", "travel action={} at={} velocity={}", action, body.position(), velocity);
            }
        }
        return mode;
    }

    /** How near (blocks) a host must be before a free fall is tested against it. */
    private static final double FALL_HOST = 3;

    /** No action and falling free (put down over a hollow, stepped off a bank): it lands on a host the way a flight does, only when one is near, never while riding. */
    private TravelMode fall() {
        if (body.isAlive() && !body.isPassenger() && !body.onGround() && !body.isInWaterOrBubble() && body.getDeltaMovement().y < 0
                && !body.level().getEntities(body, body.getBoundingBox().inflate(FALL_HOST), e -> e instanceof SurfaceHost).isEmpty())
            ContactResolver.resolve(body);
        return TravelMode.PASS;
    }

    /** The water's lift ({@link Buoyancy#bodyLift}) for the share of the body under water over five columns of its box: it floats about half under, lift capped at 0.085. */
    private void buoy() {
        var box = body.getBoundingBox();
        double x = body.getX(), z = body.getZ(), d = body.getBbWidth() * .35;
        double under = sampleWater(box, x, z, 0);
        under = sampleWater(box, x - d, z - d, under);
        under = sampleWater(box, x + d, z - d, under);
        under = sampleWater(box, x - d, z + d, under);
        under = sampleWater(box, x + d, z + d, under);
        double fraction = box.getYsize() <= 0 ? 0 : Math.clamp(under / (5 * box.getYsize()), 0, 1);
        if (fraction <= 0) return;
        Vec3 v = body.getDeltaMovement();
        double lift = Buoyancy.bodyLift(fraction, v.y);
        Motor.velocity(body, v.add(0, lift > 0 ? Math.max(0, Math.min(lift, .085 - v.y)) : lift, 0), "buoyancy");
    }

    private double sampleWater(AABB box, double x, double z, double under) {
        var level = body.level();
        int cellX = Mth.floor(x), cellZ = Mth.floor(z), top = Mth.floor(box.maxY);
        for (int y = Mth.floor(box.minY); y <= top; y++) {
            var at = buoyancySample.set(cellX, y, cellZ);
            if (!level.hasChunkAt(at)) continue;
            var fluid = level.getFluidState(at);
            if (fluid.is(FluidTags.WATER))
                under += Math.max(0, Math.min(box.maxY, y + fluid.getHeight(level, at)) - Math.max(box.minY, y));
        }
        return under;
    }

    private TravelMode drive() {
        Action action = current;
        if ((owner == null || !owner.active()) && action.interruptible()) {
            abortNow("owner_inactive");
            return TravelMode.PASS;
        }
        if (action instanceof Walk && owner.dropped()) {
            abortNow("owner_dropped");
            return TravelMode.PASS;
        }
        if (action == flinched) {
            long tick = now();
            if (tick < flinchEnd) {
                // Startled: it holds still where it is, its own progress unjudged, and goes on after.
                SurfaceApproach.haltInput(body);
                windowStart = tick;
                return TravelMode.PASS;
            }
            flinched = null;
            GameplayLog.event(body, "action", "resumed id={} after={}", action.id(), tick - flinchStart);
        }
        Progress progress = action.tick(body);
        if (progress instanceof Outcome outcome) {
            finish(outcome);
            return TravelMode.PASS;
        }
        if (!(progress instanceof Running running)) {
            finish(Outcome.of(Reason.NO_PROGRESS, 0, "tick returned no progress"));
            return TravelMode.PASS;
        }
        long tick = now();
        currentMetric = running.metric();
        if (running.metric() < bestMetric - action.progressEpsilon()) {
            bestMetric = running.metric();
            windowStart = tick;
        } else if (running.replanned()) {
            windowStart = tick;
        } else if (tick - windowStart >= action.progressWindow()) {
            double moved = Double.isInfinite(bestMetric) ? 0 : Math.max(0, bestMetric - running.metric());
            finish(Outcome.of(Reason.NO_PROGRESS, moved,
                    String.format(Locale.ROOT, "window=%d metric=%.2f", action.progressWindow(), running.metric())));
            return TravelMode.PASS;
        }
        return running.travel();
    }

    /**
     * A startle (YukkuriEntity#flinch): the current action holds still for {@code ticks}, then goes on where it was; any new action
     * ends the flinch at once (the fright may send the body elsewhere). Returns whether an action was held: none runs, or an
     * uninterruptible or airborne stretch finishes as it is.
     */
    public boolean flinch(int ticks) {
        if (current == null || !current.interruptible() || current.airborne()) return false;
        flinched = current;
        flinchStart = now();
        flinchEnd = flinchStart + ticks;
        GameplayLog.event(body, "action", "paused id={} owner={} for={} why=flinch", current.id(), owner.ownerId(), ticks);
        return true;
    }

    /** A startle holds this body's action still now. */
    public boolean flinching() { return flinched != null && current == flinched && now() < flinchEnd; }

    /** The tick the running flinch began. */
    public long flinchStart() { return flinchStart; }

    /** The interrupt bridge: stop now if interruptible, otherwise finish the short physical stretch; a real completion remains Done. */
    public void interrupt(String why) {
        boolean holdingThroughFright = "fright".equals(why) && current instanceof Grab grab && body.hasPassenger(grab.target())
                && body.family().carry().ownsLift(grab.target());
        if (!holdingThroughFright) stop(why);
        Release.interrupted(body, why == null ? "interrupted" : why);
    }

    private void stop(String why) {
        if (current == null) return;
        if (current.interruptible()) {
            abortNow(why == null ? "interrupted" : why);
            return;
        }
        interrupted = true;
        interruptedWhy = why == null ? "interrupted" : why;
    }

    /** The HURT bridge: water damage (drowning, soaking) only takes health and stops nothing; a real hit interrupts. */
    public void hurt(DamageSource source) {
        if (source != null && YukkuriLife.isWaterDamage(source)) {
            if (current != null) {
                int suppressed = GameplayLog.admit(body, "action", "kept_through_water", REFUSED_WINDOW);
                if (suppressed >= 0) GameplayLog.limitedEvent(body, "action", suppressed,
                        "kept id={} owner={} through damage={}", current.id(), owner.ownerId(), source.getMsgId());
            }
            return;
        }
        interrupt("hurt");
    }

    /** {@code body.action} status: the current id and the owner, or idle. */
    public String detail() {
        return current == null ? "idle" : current.id() + " owner=" + owner.ownerId();
    }

    /** {@code body.last} status: the last outcome, its reason and its shortfall. */
    public String lastDetail() {
        return last == null ? "none" : last.label() + " " + fields(last);
    }

    /** The attachment description of the last settle; {@link Attach} owns the transition. */
    String settled() { return settled; }

    void settled(String text) { settled = text == null ? "" : text; }

    /** Writes {@code ATTACH_KIND} only when the kind changed. */
    void syncAttach(byte kind) {
        if (kind == attachKind) return;
        attachKind = kind;
        body.syncComponentData(ATTACH_KIND, kind);
    }

    private void start(Action action, MotorOwner candidate) {
        long tick = now();
        if (tick < flinchEnd && flinched != null)
            GameplayLog.event(body, "action", "flinch yields id={} to={} after={}", flinched.id(), action.id(), tick - flinchStart);
        flinched = null;
        flinchEnd = 0;
        current = action;
        owner = candidate;
        lastTick = tick;
        bestMetric = Double.POSITIVE_INFINITY;
        currentMetric = Double.NaN;
        windowStart = tick;
        interrupted = false;
        interruptedWhy = "";
        action.start(body);
        var display = new CompoundTag();
        display.putString("Id", action.id());
        display.putLong("Start", tick);
        display.putInt("Source", action.motionSource());
        body.syncComponentData(MOTOR_ACTION, display);
        String detail = action.startDetail();
        GameplayLog.event(body, "action", detail.isEmpty() ? "start id={} owner={}" : "start id={} owner={} {}",
                action.id(), candidate.ownerId(), detail);
    }

    private void finish(Outcome raw) {
        Action action = current;
        if (action == null) return;
        MotorOwner completedOwner = owner;
        Outcome outcome = raw == null ? Outcome.of(Reason.NO_PROGRESS, 0, "no outcome") : raw;
        if (interrupted) {
            outcome = outcome.afterCancellation(interruptedWhy);
            if (outcome instanceof Outcome.Done)
                GameplayLog.event(body,"action","completed id={} despite cancellation={}",action.id(),interruptedWhy);
        }
        current = null;
        owner = null;
        interrupted = false;
        interruptedWhy = "";
        last = outcome;
        lastAction = action.id();
        lastTick = now();
        endedPose = action.pose();
        endedPoseTick = lastTick;
        action.finished(body, outcome);
        completedOwner.finished(action, outcome);
        Attach.settle(body, "action_end:" + outcome.label());
        String detail = action.endDetail(outcome);
        GameplayLog.event(body, "action", detail.isEmpty() ? "end id={} outcome={} {}" : "end id={} outcome={} {} {}",
                action.id(), outcome.label(), fields(outcome), detail);
        body.syncComponentData(MOTOR_ACTION, new CompoundTag());
    }

    private void abortNow(String why) {
        Action action = current;
        if (action == null) return;
        action.abort(body, why);
        finish(new Outcome.Interrupted(why));
    }

    private void refused(MotorOwner requester, Action action, String reason) {
        startRefusal = new StartRefusal(requester, action, reason, owner == null ? "none" : owner.ownerId());
        int suppressed = GameplayLog.admit(body, "action", "refused:" + reason, REFUSED_WINDOW);
        if (suppressed >= 0) GameplayLog.limitedEvent(body, "action", suppressed,
                "refused id={} owner={} current={} reason={} detail={}",
                action.id(), owner == null ? "none" : owner.ownerId(),
                current == null ? "idle" : current.id(), reason, refusal == null ? "" : detailOf(refusal));
    }

    private long now() { return body.level().getGameTime(); }

    private static String fields(Outcome outcome) {
        if (outcome instanceof Outcome.Done done) return "detail=" + done.detail();
        if (outcome instanceof Outcome.Interrupted interrupted) return "why=" + interrupted.why();
        return String.format(Locale.ROOT, "reason=%s shortfall=%.2f detail=%s",
                outcome.reason(), outcome.shortfall(), detailOf(outcome));
    }

    private static String detailOf(Outcome outcome) {
        if (outcome instanceof Outcome.Blocked blocked) return blocked.detail();
        if (outcome instanceof Outcome.Incapable incapable) return incapable.detail();
        if (outcome instanceof Outcome.Lost lost) return lost.detail();
        return "";
    }
}
