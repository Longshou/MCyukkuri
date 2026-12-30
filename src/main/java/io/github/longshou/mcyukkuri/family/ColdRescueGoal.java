package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import io.github.longshou.mcyukkuri.life.ColdRescuePolicy;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Single Drive executor for rescuing a cold-stiffened non-adult child and calling for help when unable to carry it.
 * Weighing uses {@link ColdRescuePolicy} (one continuous formula for parents, kin, friends, and strangers alike; no relation gates).
 * Unable carriers (too young, weak/too big, mouth full, pregnant, etc.) run between the child and the next known grown yukkuri
 * or human (pet's own owner first), turn to them, call, lead toward the child, and wait. Ends cleanly on helped, refused,
 * own-cold stay, or child dead.
 */
public final class ColdRescueGoal extends DriveGoal {
    private enum Mode {
        NONE, RESCUE,
        CALL_SCAN, CALL_RUN_HELPER, CALL_SPEAK, CALL_LEAD_CHILD, CALL_WAIT, CALL_RETURN_STAY,
        FOLLOW_PLAYER, RELIEVED
    }

    private record HeardCall(UUID callerId, Vec3 childAt, long until) {}
    private record EndedChild(WorldSignature sig, long until, String reason, double exposure) {}

    private static final int HEARD_TTL = 400;
    private static final int ENDED_TTL = 400;
    private static final int CALL_SCAN_TICKS = 60;
    private static final int CALL_SPEAK_TICKS = 36;
    private static final int CALL_LEAD_MAX_TICKS = 70;
    private static final int CALL_WAIT_TICKS = 100;
    private static final int REFUSED_STAY_TICKS = 80;
    private static final int OWN_COLD_STAY_TICKS = 160;
    private static final int RELIEVED_TICKS = 50;
    private static final int FOLLOW_PLAYER_MAX_TICKS = 600;
    private static final double CALL_REACH = 3.5;
    private static final double LEAD_STEP = 4.5;

    private final YukkuriEntity self;
    private final GoTo.Travel travel = new GoTo.Travel();
    private final Map<UUID, HeardCall> heardCalls = new HashMap<>(2);
    private final Map<UUID, EndedChild> endedChildren = new HashMap<>(4);
    private final Set<UUID> triedHelpers = new HashSet<>(4);

    private Mode mode = Mode.NONE;
    private YukkuriEntity child;
    private UUID childId;
    private Vec3 lastChildPos;
    private LivingEntity helper;
    private UUID helperId;
    private double helperLastChildDist = Double.MAX_VALUE;
    private int round, phaseTicks, totalTicks;
    private float scanStartYaw;
    private String stayResult = "refused";
    private String endResult;
    private boolean rescuedByPlayer;
    private boolean spokeGo;

    // Transient sensory memory when watching a player carry/release a stiff child or watching the child thaw.
    private UUID playerCarrierChild, playerCarrierId;
    private long playerCarrierUntil;
    private UUID warmedChildId;
    private long warmedUntil;

    public ColdRescueGoal(YukkuriEntity self) {
        super(self);
        this.self = self;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** True while this body is actively walking to pick up {@code targetId} for cold rescue. */
    public boolean isRescuing(UUID targetId) {
        return mode == Mode.RESCUE && targetId != null && targetId.equals(childId);
    }

    /** True when this body heard someone actively calling for help about {@code targetId}. */
    boolean heardCallFor(UUID targetId) {
        var h = heardCalls.get(targetId);
        return h != null && self.level().getGameTime() < h.until();
    }

    /** Records a cold-rescue call emitted by {@code caller} about {@code target} (already gated by {@link Senses}). */
    void heardCall(YukkuriEntity caller, YukkuriEntity target) {
        if (caller == self || target == self || !target.isAlive() || !target.coldStiff() || target.family().adult()) return;
        if (!Senses.awake(self) || self.isPanicking() || self.coldStiff() || self.body().dying()) return;
        long now = self.level().getGameTime();
        heardCalls.put(target.getUUID(), new HeardCall(caller.getUUID(), target.position(), now + HEARD_TTL));
        // A fresh call from another witness reopens a previous non-cold refusal so the listener re-weighs with called=true.
        var ended = endedChildren.get(target.getUUID());
        if (ended != null && !"own_cold_stay".equals(ended.reason()) && !"helped".equals(ended.reason()))
            endedChildren.remove(target.getUUID());
        if (mode == Mode.NONE) self.getLookControl().setLookAt(caller.getEyePosition());
        var in = weighInput(target, true);
        double score = ColdRescuePolicy.weigh(in);
        String cap = ParentCarry.capacityProblem(self, target);
        GameplayLog.limited(self, "cold_rescue", "heard." + target.getUUID(), 120,
                "heard call child={} caller={} score={} cap={} decision={}",
                target.getUUID(), caller.getUUID(), fmt(score), cap == null ? "capable" : cap,
                score > 0 && cap == null ? "rescue" : ColdRescuePolicy.wantsToCall(in) && ColdRescuePolicy.callableRefusal(cap) ? "call" : "refuse");
        if (score > 0) self.drive().urgent();
    }

    /** Passive notification when a player lifts a stiff child into a basket. */
    public static void onPlayerCarried(ServerLevel level, Player player, YukkuriEntity target) {
        if (!target.coldStiff() || target.family().adult()) return;
        for (var y : level.getEntitiesOfClass(YukkuriEntity.class, target.getBoundingBox().inflate(ColdRescuePolicy.HELP_SEARCH_RANGE))) {
            var goal = y.family().coldRescue();
            if (goal == null || y == target || !Senses.awake(y)) continue;
            if (!Senses.sees(y, player) && !Senses.sees(y, target) && !target.getUUID().equals(goal.childId)) continue;
            goal.playerCarrierChild = target.getUUID();
            goal.playerCarrierId = player.getUUID();
            goal.playerCarrierUntil = level.getGameTime() + FOLLOW_PLAYER_MAX_TICKS;
            if (target.getUUID().equals(goal.childId) && goal.mode != Mode.NONE) {
                goal.helper = player;
                goal.helperId = player.getUUID();
                goal.rescuedByPlayer = true;
                y.drive().urgent();
            }
        }
    }

    /** Passive notification when a player sets a stiff child down out of a basket. */
    public static void onPlayerReleased(ServerLevel level, Player player, YukkuriEntity target) {
        if (target.family().adult()) return;
        boolean warm = !target.life().temperature().coldAt(target.blockPosition());
        for (var y : level.getEntitiesOfClass(YukkuriEntity.class, target.getBoundingBox().inflate(ColdRescuePolicy.HELP_SEARCH_RANGE))) {
            var goal = y.family().coldRescue();
            if (goal == null || y == target || !target.getUUID().equals(goal.playerCarrierChild)) continue;
            if (warm) {
                goal.warmedChildId = target.getUUID();
                goal.warmedUntil = level.getGameTime() + 200;
                goal.rescuedByPlayer = true;
                y.drive().urgent();
            } else {
                goal.playerCarrierChild = null;
                goal.playerCarrierId = null;
            }
        }
    }

    /** Passive notification when a stiff child finishes thawing. */
    public static void onChildThawed(ServerLevel level, YukkuriEntity target) {
        if (target.family().adult()) return;
        for (var y : level.getEntitiesOfClass(YukkuriEntity.class, target.getBoundingBox().inflate(ColdRescuePolicy.HELP_SEARCH_RANGE))) {
            var goal = y.family().coldRescue();
            if (goal == null || y == target || !target.getUUID().equals(goal.childId)) continue;
            goal.warmedChildId = target.getUUID();
            goal.warmedUntil = level.getGameTime() + 200;
            y.drive().urgent();
        }
    }

    /** Public helper for {@link ParentCarry#rescueColdAllowed}: one weighing over perceived child and caller state. */
    ColdRescuePolicy.Input weighInput(YukkuriEntity target, boolean called) {
        var p = self.life().personality();
        double relBond = Bonds.bondStrength(self, target.getUUID(), target.family().partner());
        double bond = ColdRescuePolicy.bondScore(relBond, Bonds.sameGroupId(self, target));
        double caring = p.temperament().caring();
        int fear = p.fear(target.getUUID());
        var threat = self.status().reactions().threat().evidence();
        if (threat != null && threat.id() != null && threat.distanceSqr(target) < 100.0) {
            fear = Math.max(fear, p.fear(threat.id()));
        }
        return new ColdRescuePolicy.Input(bond, caring, called,
                self.life().temperature().exposureShare(),
                self.life().nutrition(),
                fear,
                self.distanceTo(target));
    }

    @Override
    protected boolean eligible() {
        if (mode != Mode.NONE) return baseFree();
        return baseFree() && !self.family().carry().carrying();
    }

    private boolean baseFree() {
        return self.isAlive() && !self.coldStiff() && !self.body().dying() && !self.life().isSleeping()
                && !self.isPanicking() && !self.isOnFire() && !self.isInWaterOrBubble()
                && !self.operations().active() && !self.mind().nonYukkuri()
                && !self.family().laboring() && !self.family().birthDuty()
                && !self.profile().houseBody() && !self.profile().dangerToYukkuri()
                && !self.isPassenger() && !self.isLeashed();
    }

    private record Choice(YukkuriEntity target, boolean rescue, double desire, double score, ColdRescuePolicy.Input input, String capProblem) {}

    private Choice pickBest() {
        long now = self.level().getGameTime();
        heardCalls.values().removeIf(h -> now >= h.until());
        endedChildren.values().removeIf(e -> now >= e.until() && !"own_cold_stay".equals(e.reason()));
        if (!(self.level() instanceof ServerLevel level)) return null;

        double range = Math.max(Senses.sightRange(self, null), ColdRescuePolicy.HELP_SEARCH_RANGE);
        var nearby = level.getEntitiesOfClass(YukkuriEntity.class, self.getBoundingBox().inflate(range, 6, range),
                y -> y != self && y.isAlive() && y.coldStiff() && !y.family().adult() && !y.isPassenger());

        Choice best = null;
        for (var cand : nearby) {
            boolean called = heardCallFor(cand.getUUID());
            if (!called && !Senses.sees(self, cand)) continue;
            if (cand.life().temperature().rewarming()) continue;
            if (endedSuppresses(cand, now)) continue;
            if (self.family().carry().alreadyBeingRescued(cand)) continue;
            var in = weighInput(cand, called);
            double score = ColdRescuePolicy.weigh(in);
            if (score <= 0.0) continue;
            String cap = ParentCarry.capacityProblem(self, cand);
            if (cap == null) {
                if (self.family().carry().pickupPaused(cand)) continue;
                if (self.family().carry().warmRescueStand(cand) == null) continue;
                double d = ColdRescuePolicy.desire(score);
                if (best == null || d > best.desire()) best = new Choice(cand, true, d, score, in, null);
            } else if (ColdRescuePolicy.callableRefusal(cap) && ColdRescuePolicy.wantsToCall(in)) {
                double d = ColdRescuePolicy.callDesire(score);
                if (best == null || d > best.desire()) best = new Choice(cand, false, d, score, in, cap);
            }
        }
        return best;
    }

    private boolean endedSuppresses(YukkuriEntity cand, long now) {
        var ended = endedChildren.get(cand.getUUID());
        if (ended == null) return false;
        if ("own_cold_stay".equals(ended.reason())) {
            if (self.life().temperature().exposureShare() < 0.60) {
                endedChildren.remove(cand.getUUID());
                return false;
            }
            return true;
        }
        var current = signature(cand);
        if (!current.equals(ended.sig()) && now >= ended.until() - ENDED_TTL / 2) {
            endedChildren.remove(cand.getUUID());
            return false;
        }
        return now < ended.until();
    }

    private WorldSignature signature(YukkuriEntity target) {
        return WorldSignature.of(target.position(), self.position(), Set.of());
    }

    @Override
    protected List<Desire> wants() {
        var held = self.drive().held();
        if (held != null && held.executor() == this && mode != Mode.NONE) return List.of(held.desire());
        var choice = pickBest();
        if (choice == null) return List.of();
        String action = choice.rescue() ? "cold_rescue" : "cold_rescue_call";
        return List.of(Desire.offer("danger", action, choice.target().getUUID(), choice.desire(),
                self.distanceTo(choice.target()), Tier.URGENT,
                () -> List.of(choice.target().getUUID(), action, choice.target().blockPosition()),
                () -> action + " child=" + choice.target().getUUID()));
    }

    @Override
    public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var choice = pickBest();
        if (choice == null || !choice.target().getUUID().equals(offer.desire().target())) return false;
        child = choice.target();
        childId = child.getUUID();
        lastChildPos = child.position();
        triedHelpers.clear();
        round = 0;
        phaseTicks = 0;
        totalTicks = 0;
        endResult = null;
        rescuedByPlayer = false;
        spokeGo = false;
        stayResult = "refused";
        travel.stop();

        if (choice.rescue()) {
            mode = Mode.RESCUE;
            helper = null;
            helperId = null;
            GameplayLog.event(self, "cold_rescue",
                    "rescue begin child={} score={} bond={} caring={} called={} exp={} nut={} fear={} dist={}",
                    childId, fmt(choice.score()), fmt(choice.input().bond()), fmt(choice.input().caring()),
                    choice.input().called(), fmt(choice.input().ownExposureShare()),
                    Math.round(choice.input().ownNutrition()), choice.input().fear(), fmt(choice.input().distance()));
        } else {
            var next = findNextHelper(child, triedHelpers);
            if (next != null) {
                assignHelper(next);
                mode = Mode.CALL_RUN_HELPER;
            } else {
                helper = null;
                helperId = null;
                scanStartYaw = self.getYHeadRot();
                mode = Mode.CALL_SCAN;
            }
            GameplayLog.event(self, "cold_rescue",
                    "call begin child={} reason={} helper={} helperKind={} score={} dist={}",
                    childId, choice.capProblem(), helperId, helperKind(helper), fmt(choice.score()), fmt(choice.input().distance()));
        }
        return true;
    }

    private void assignHelper(LivingEntity next) {
        helper = next;
        helperId = next.getUUID();
        helperLastChildDist = lastChildPos == null ? Double.MAX_VALUE : next.position().distanceTo(lastChildPos);
        round = 0;
        phaseTicks = 0;
    }

    private String helperKind(LivingEntity e) {
        if (e == null) return "none";
        if (e instanceof Player p) return self.pet().owned(p) ? "owner" : "player";
        if (e instanceof HumanNpc) return "npc";
        return "yukkuri";
    }

    @Override
    public boolean stillValid() {
        return mode != Mode.NONE && endResult == null && baseFree() && totalTicks < 1600;
    }

    @Override
    public Step advance() {
        totalTicks++;
        phaseTicks++;
        if (child != null && child.isAlive()) lastChildPos = child.position();

        // Check global endings first.
        if (mode != Mode.RELIEVED && mode != Mode.FOLLOW_PLAYER) {
            if (isPlayerCarryingChild()) {
                if (attachPlayerCarrier()) {
                    mode = Mode.FOLLOW_PLAYER;
                    phaseTicks = 0;
                    rescuedByPlayer = true;
                    GameplayLog.event(self, "cold_rescue", "caller follows player helper={} child={}", helperId, childId);
                    return Step.RUNNING;
                }
            }
            if (isChildWarmedOrSaved()) {
                if (mode == Mode.RESCUE) {
                    endResult = "child_warmed";
                    return Step.DONE;
                }
                enterRelieved();
                return Step.RUNNING;
            }
            if (child == null || !child.isAlive() || child.isRemoved()) {
                endResult = "child_dead";
                return Step.DONE;
            }
        }

        return switch (mode) {
            case RESCUE -> stepRescue();
            case CALL_SCAN -> stepCallScan();
            case CALL_RUN_HELPER -> stepRunHelper();
            case CALL_SPEAK -> stepCallSpeak();
            case CALL_LEAD_CHILD -> stepLeadChild();
            case CALL_WAIT -> stepCallWait();
            case CALL_RETURN_STAY -> stepReturnStay();
            case FOLLOW_PLAYER -> stepFollowPlayer();
            case RELIEVED -> stepRelieved();
            case NONE -> Step.DONE;
        };
    }

    private Step stepRescue() {
        if (!child.coldStiff()) {
            endResult = "thawed";
            return Step.DONE;
        }
        if (child.getVehicle() == self) {
            endResult = "mounted";
            return Step.DONE;
        }
        if (child.isPassenger() || self.family().carry().alreadyBeingRescuedByOther(self, child)) {
            endResult = "other_rescuer";
            return Step.DONE;
        }
        if (self.life().temperature().exposureShare() >= ColdRescuePolicy.MAX_RESCUE_EXPOSURE
                || self.life().nutrition() < ColdRescuePolicy.MIN_RESCUE_NUTRITION) {
            endResult = "own_limit";
            recordEnd("own_cold_stay");
            return Step.FAILED;
        }
        if (!spokeGo && self.distanceToSqr(child) <= 64.0) {
            spokeGo = true;
            self.showReaction(YukkuriAction.CALL_CHILD, "concerned", "cold_rescue_go",
                    Math.min(20, YukkuriAction.CALL_CHILD.durationTicks()), FaceRules.Tier.MEDIUM, child);
        }
        var step = self.family().carry().tickPickup(child, ParentCarry.Purpose.RESCUE_COLD, travel);
        if (step == ParentCarry.Step.FAILED) {
            endResult = "pickup_failed";
            return Step.FAILED;
        }
        return Step.RUNNING;
    }

    private Step stepCallScan() {
        if (checkCallerTooCold()) return Step.RUNNING;
        SurfaceApproach.halt(self);
        float yaw = scanStartYaw + phaseTicks * 6.5f;
        SurfaceApproach.face(self, yaw);
        self.getLookControl().setLookAt(self.getEyePosition().add(Vec3.directionFromRotation(0, yaw).scale(4.0)));
        if (phaseTicks == 1) {
            self.showReaction(YukkuriAction.LOOK_AROUND, "anxious_wait", "",
                    CALL_SCAN_TICKS, FaceRules.Tier.MEDIUM, child);
        }
        if (phaseTicks % 4 == 1) {
            var found = findNextHelper(child, triedHelpers);
            if (found != null) {
                assignHelper(found);
                mode = Mode.CALL_RUN_HELPER;
                GameplayLog.event(self, "cold_rescue", "call spotted helper={} kind={} child={}",
                        helperId, helperKind(found), childId);
                return Step.RUNNING;
            }
        }
        if (phaseTicks >= CALL_SCAN_TICKS) {
            stayResult = "refused";
            mode = Mode.CALL_RETURN_STAY;
            phaseTicks = 0;
        }
        return Step.RUNNING;
    }

    private Step stepRunHelper() {
        if (checkCallerTooCold()) return Step.RUNNING;
        if (helper == null || !helper.isAlive() || helper.isRemoved()) {
            return advanceToNextHelper();
        }
        if (self.distanceToSqr(helper) <= CALL_REACH * CALL_REACH) {
            travel.stop();
            SurfaceApproach.halt(self);
            mode = Mode.CALL_SPEAK;
            phaseTicks = 0;
            return Step.RUNNING;
        }
        if (phaseTicks > 160) return advanceToNextHelper();
        var result = travel.tick("cold_rescue_seek", self, helper.position(), 1.25,
                () -> self.distanceToSqr(helper) <= CALL_REACH * CALL_REACH, helper);
        if (result != io.github.longshou.mcyukkuri.intent.IntentRunner.Result.RUNNING
                && result != io.github.longshou.mcyukkuri.intent.IntentRunner.Result.DONE) {
            return advanceToNextHelper();
        }
        return Step.RUNNING;
    }

    private Step stepCallSpeak() {
        if (checkCallerTooCold()) return Step.RUNNING;
        if (helper == null || !helper.isAlive() || helper.isRemoved()) {
            return advanceToNextHelper();
        }
        SurfaceApproach.halt(self);
        SurfaceApproach.face(self, SurfaceApproach.yaw(self.position(), helper.position()));
        self.getLookControl().setLookAt(helper.getEyePosition());
        if (phaseTicks == 1) {
            final YukkuriEntity targetChild = child;
            final LivingEntity targetHelper = helper;
            self.showReaction(YukkuriAction.CALL_CHILD, "open_cry", "",
                    CALL_SPEAK_TICKS, FaceRules.Tier.MEDIUM, targetHelper);
            self.speakResolvedTo("cold_rescue_call", 3, targetHelper, spoken -> {
                if (spoken || self.mouthObstructed()) broadcastCall(targetChild);
            });
            GameplayLog.event(self, "cold_rescue", "call speak child={} helper={} kind={} round={}/{}",
                    childId, helperId, helperKind(targetHelper), round + 1, ColdRescuePolicy.MAX_ROUNDS_PER_HELPER);
        }
        if (phaseTicks >= CALL_SPEAK_TICKS) {
            mode = Mode.CALL_LEAD_CHILD;
            phaseTicks = 0;
            travel.stop();
        }
        return Step.RUNNING;
    }

    private void broadcastCall(YukkuriEntity targetChild) {
        if (!(self.level() instanceof ServerLevel level) || targetChild == null || !targetChild.isAlive()) return;
        for (var witness : Senses.witnesses(level, self.getEyePosition(), null, Cue.COLD_CRY, self)) {
            var listener = witness.body();
            var otherGoal = listener.family().coldRescue();
            if (otherGoal != null) otherGoal.heardCall(self, targetChild);
        }
    }

    private Step stepLeadChild() {
        if (checkCallerTooCold()) return Step.RUNNING;
        Vec3 childPos = lastChildPos;
        if (childPos == null) {
            endResult = "child_dead";
            return Step.DONE;
        }
        Vec3 toChild = childPos.subtract(self.position());
        double dist = toChild.horizontalDistance();
        Vec3 leadTarget = dist <= LEAD_STEP + 1.0 ? childPos
                : self.position().add(toChild.normalize().scale(LEAD_STEP));
        if (phaseTicks == 1) {
            self.showReaction(YukkuriAction.WALK_LOOK_BACK, "anxious_wait", "",
                    24, FaceRules.Tier.SHORT, helper);
        }
        boolean arrived = self.position().subtract(leadTarget).horizontalDistanceSqr() <= 1.2 * 1.2 || phaseTicks >= CALL_LEAD_MAX_TICKS;
        if (arrived) {
            travel.stop();
            SurfaceApproach.halt(self);
            mode = Mode.CALL_WAIT;
            phaseTicks = 0;
            if (helper != null && helper.isAlive()) {
                helperLastChildDist = helper.position().distanceTo(childPos);
            }
            return Step.RUNNING;
        }
        travel.tick("cold_rescue_lead", self, leadTarget, 1.2,
                () -> self.position().subtract(leadTarget).horizontalDistanceSqr() <= 1.2 * 1.2, child);
        return Step.RUNNING;
    }

    private Step stepCallWait() {
        if (checkCallerTooCold()) return Step.RUNNING;
        SurfaceApproach.halt(self);
        if (helper != null && helper.isAlive()) {
            // Glance back and forth between the helper and the frozen child so a person reads the intent plainly.
            boolean lookHelper = phaseTicks % 40 < 26;
            Vec3 lookAt = lookHelper ? helper.getEyePosition() : lastChildPos;
            if (lookAt != null) {
                SurfaceApproach.face(self, SurfaceApproach.yaw(self.position(), lookAt));
                self.getLookControl().setLookAt(lookAt);
            }
            if (phaseTicks == 1) {
                self.showReaction(YukkuriAction.LOOK_AROUND, "anxious_wait", "",
                        30, FaceRules.Tier.SHORT, helper);
            }
            if (helper instanceof YukkuriEntity yHelper) {
                if (yHelper.family().coldRescue() != null && yHelper.family().coldRescue().isRescuing(childId)
                        || child.getVehicle() == yHelper) {
                    enterRelieved();
                    return Step.RUNNING;
                }
            } else if (lastChildPos != null) {
                double nowDist = helper.position().distanceTo(lastChildPos);
                if (nowDist + 1.5 <= helperLastChildDist) {
                    helperLastChildDist = nowDist;
                    // Person is following toward the child — lead them further if not yet near the child!
                    if (self.position().distanceToSqr(lastChildPos) > 4.0 * 4.0) {
                        mode = Mode.CALL_LEAD_CHILD;
                        phaseTicks = 0;
                        return Step.RUNNING;
                    }
                    phaseTicks = 0; // wait beside child while person arrives
                }
            }
        }
        if (phaseTicks >= CALL_WAIT_TICKS) {
            round++;
            if (round < ColdRescuePolicy.MAX_ROUNDS_PER_HELPER && helper != null && helper.isAlive()
                    && self.distanceToSqr(helper) <= ColdRescuePolicy.OWNER_SEARCH_RANGE * ColdRescuePolicy.OWNER_SEARCH_RANGE) {
                mode = Mode.CALL_RUN_HELPER;
                phaseTicks = 0;
                return Step.RUNNING;
            }
            return advanceToNextHelper();
        }
        return Step.RUNNING;
    }

    private Step advanceToNextHelper() {
        travel.stop();
        if (helperId != null) {
            triedHelpers.add(helperId);
            GameplayLog.event(self, "cold_rescue", "helper no_response child={} helper={}", childId, helperId);
        }
        if (triedHelpers.size() < ColdRescuePolicy.MAX_HELPERS_TRIED) {
            var next = findNextHelper(child, triedHelpers);
            if (next != null) {
                assignHelper(next);
                mode = Mode.CALL_RUN_HELPER;
                return Step.RUNNING;
            }
        }
        stayResult = "refused";
        mode = Mode.CALL_RETURN_STAY;
        phaseTicks = 0;
        return Step.RUNNING;
    }

    private boolean checkCallerTooCold() {
        if (ColdRescuePolicy.callerTooCold(self.life().temperature().exposureShare())) {
            travel.stop();
            stayResult = "own_cold_stay";
            mode = Mode.CALL_RETURN_STAY;
            phaseTicks = 0;
            GameplayLog.event(self, "cold_rescue", "caller gives up own_cold child={} exp={}",
                    childId, fmt(self.life().temperature().exposureShare()));
            return true;
        }
        return false;
    }

    private Step stepReturnStay() {
        int hold = "own_cold_stay".equals(stayResult) ? OWN_COLD_STAY_TICKS : REFUSED_STAY_TICKS;
        if (lastChildPos != null && self.position().distanceToSqr(lastChildPos) > 2.2 * 2.2 && phaseTicks < 100) {
            travel.tick("cold_rescue_stay", self, lastChildPos, 1.1,
                    () -> self.position().distanceToSqr(lastChildPos) <= 2.2 * 2.2, child);
            return Step.RUNNING;
        }
        travel.stop();
        SurfaceApproach.halt(self);
        if (lastChildPos != null) {
            SurfaceApproach.face(self, SurfaceApproach.yaw(self.position(), lastChildPos));
            self.getLookControl().setLookAt(lastChildPos);
        }
        if (phaseTicks == 1 || phaseTicks % 50 == 1) {
            if ("own_cold_stay".equals(stayResult)) {
                self.showReaction(YukkuriAction.COLD_CURL, "cold", "cold",
                        45, FaceRules.Tier.MEDIUM, child);
            } else {
                self.showReaction(YukkuriAction.DROOP, "side_teary", "",
                        45, FaceRules.Tier.MEDIUM, child);
            }
        }
        if (phaseTicks >= hold) {
            endResult = stayResult;
            recordEnd(stayResult);
            return Step.DONE;
        }
        return Step.RUNNING;
    }

    private Step stepFollowPlayer() {
        long now = self.level().getGameTime();
        if (warmedChildId != null && warmedChildId.equals(childId) && now < warmedUntil
                || child != null && child.isAlive() && (!child.coldStiff() || child.life().temperature().rewarming())) {
            rescuedByPlayer = true;
            enterRelieved();
            return Step.RUNNING;
        }
        if (helper == null || !helper.isAlive() || helper.isRemoved()
                || self.distanceToSqr(helper) > ColdRescuePolicy.OWNER_SEARCH_RANGE * ColdRescuePolicy.OWNER_SEARCH_RANGE
                || phaseTicks >= FOLLOW_PLAYER_MAX_TICKS) {
            endResult = "player_left";
            return Step.DONE;
        }
        if (self.distanceToSqr(helper) > 3.0 * 3.0) {
            travel.tick("cold_rescue_follow", self, helper.position(), 1.15,
                    () -> self.distanceToSqr(helper) <= 3.0 * 3.0, helper);
        } else {
            travel.stop();
            SurfaceApproach.halt(self);
            SurfaceApproach.face(self, SurfaceApproach.yaw(self.position(), helper.position()));
        }
        self.getLookControl().setLookAt(helper.getEyePosition());
        return Step.RUNNING;
    }

    private void enterRelieved() {
        travel.stop();
        SurfaceApproach.halt(self);
        mode = Mode.RELIEVED;
        phaseTicks = 0;
        LivingEntity target = helper != null && helper.isAlive() ? helper : child;
        self.showReaction(YukkuriAction.NOD, "teary_smile", "cold_rescue_relieved",
                40, FaceRules.Tier.MEDIUM, target);
        if (rescuedByPlayer && helperId != null) {
            self.life().personality().relationshipChanged(helperId, 5, -4);
        }
    }

    private Step stepRelieved() {
        SurfaceApproach.halt(self);
        if (child != null && child.isAlive()) self.getLookControl().setLookAt(child.getEyePosition());
        else if (helper != null && helper.isAlive()) self.getLookControl().setLookAt(helper.getEyePosition());
        if (phaseTicks >= RELIEVED_TICKS) {
            endResult = rescuedByPlayer ? "helped_by_player" : "helped";
            recordEnd("helped");
            return Step.DONE;
        }
        return Step.RUNNING;
    }

    private boolean isPlayerCarryingChild() {
        return childId != null && childId.equals(playerCarrierChild) && self.level().getGameTime() < playerCarrierUntil;
    }

    private boolean attachPlayerCarrier() {
        if (!(self.level() instanceof ServerLevel level) || playerCarrierId == null) return false;
        var player = level.getPlayerByUUID(playerCarrierId);
        if (player == null || !player.isAlive() || player.isSpectator()) return false;
        helper = player;
        helperId = player.getUUID();
        return true;
    }

    private boolean isChildWarmedOrSaved() {
        long now = self.level().getGameTime();
        if (childId != null && childId.equals(warmedChildId) && now < warmedUntil) return true;
        if (child != null && child.isAlive() && !child.isRemoved()) {
            if (!child.coldStiff() || child.life().temperature().rewarming()) return true;
            if (child.getVehicle() instanceof YukkuriEntity carrier && carrier != self && carrier.family().carry().rescuingCold()) {
                helper = carrier;
                helperId = carrier.getUUID();
                return true;
            }
        }
        return false;
    }

    /** Picks the best known adult yukkuri or non-hostile human to ask for help (pet's own owner strictly first). */
    private LivingEntity findNextHelper(YukkuriEntity target, Set<UUID> excluded) {
        if (!(self.level() instanceof ServerLevel level)) return null;
        var p = self.life().personality();
        UUID ownerId = self.pet().owner();
        double scan = Math.max(ColdRescuePolicy.HELP_SEARCH_RANGE, ownerId != null ? ColdRescuePolicy.OWNER_SEARCH_RANGE : 0);
        AABB box = self.getBoundingBox().inflate(scan, 6, scan);

        LivingEntity best = null;
        double bestRank = Double.MAX_VALUE;

        // 1. Players (owner strictly first when known/within OWNER_SEARCH_RANGE)
        for (Player player : level.players()) {
            if (!player.isAlive() || player.isSpectator() || excluded.contains(player.getUUID())) continue;
            boolean isOwner = ownerId != null && ownerId.equals(player.getUUID());
            double maxDist = isOwner ? ColdRescuePolicy.OWNER_SEARCH_RANGE : ColdRescuePolicy.HELP_SEARCH_RANGE;
            double dist = self.distanceTo(player);
            if (dist > maxDist || p.fear(player.getUUID()) >= 60) continue;
            boolean knowsPerson = self.person().fix() != null && player.getUUID().equals(self.person().fix().id());
            if (!isOwner && !knowsPerson && !Senses.sees(self, player)) continue;
            double rank = ColdRescuePolicy.helperRank(isOwner, dist);
            if (rank < bestRank) { bestRank = rank; best = player; }
        }

        // 2. Non-hostile awake HumanNpc
        for (HumanNpc npc : level.getEntitiesOfClass(HumanNpc.class, box, n -> n.isAlive() && !n.resting() && !n.isTrading())) {
            if (excluded.contains(npc.getUUID()) || p.fear(npc.getUUID()) >= 60) continue;
            if (!Senses.sees(self, npc)) continue;
            double rank = ColdRescuePolicy.helperRank(false, self.distanceTo(npc));
            if (rank < bestRank) { bestRank = rank; best = npc; }
        }

        // 3. Awake, capable, grown non-predator yukkuri
        for (YukkuriEntity adult : level.getEntitiesOfClass(YukkuriEntity.class, box,
                y -> y != self && y != target && y.isAlive() && y.family().adult()
                        && !y.coldStiff() && !y.isPanicking() && !y.profile().dangerToYukkuri()
                        && !y.profile().houseBody() && Senses.awake(y))) {
            if (excluded.contains(adult.getUUID()) || p.fear(adult.getUUID()) >= 60) continue;
            if (!Senses.sees(self, adult)) continue;
            double rank = ColdRescuePolicy.helperRank(false, self.distanceTo(adult));
            if (rank < bestRank) { bestRank = rank; best = adult; }
        }
        return best;
    }

    private void recordEnd(String reason) {
        if (childId == null || child == null) return;
        endedChildren.put(childId, new EndedChild(signature(child), self.level().getGameTime() + ENDED_TTL,
                reason, self.life().temperature().exposureShare()));
    }

    @Override
    public void end(String reason) {
        travel.stop();
        SurfaceApproach.halt(self);
        String finalResult = endResult != null ? endResult : reason;
        if (childId != null) {
            GameplayLog.event(self, "cold_rescue", "end mode={} child={} helper={} result={} ticks={}",
                    mode.name().toLowerCase(Locale.ROOT), childId, helperId, finalResult, totalTicks);
        }
        mode = Mode.NONE;
        child = null;
        childId = null;
        lastChildPos = null;
        helper = null;
        helperId = null;
        endResult = null;
        rescuedByPlayer = false;
        spokeGo = false;
        phaseTicks = 0;
        totalTicks = 0;
        triedHelpers.clear();
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
