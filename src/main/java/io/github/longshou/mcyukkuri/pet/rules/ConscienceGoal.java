package io.github.longshou.mcyukkuri.pet.rules;

import io.github.longshou.mcyukkuri.badge.BadgeConduct;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.Duty;
import io.github.longshou.mcyukkuri.life.GlassSight;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.CoverSearch;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

public final class ConscienceGoal extends DriveGoal {
    private static final double WANT = 92;
    private static final double BESIDE_CHILD = 1.5;
    private static final int APPROACH_TICKS = 400;
    /** Walk up, bow, lie low for at most fifteen seconds, take the answer and close: well inside this. */
    private static final int PENANCE_TICKS = 1200;
    private final YukkuriEntity pet;
    private LivingEntity owner;
    private BadgeConduct.Case brood;
    private ArcStyle style;
    private YukkuriEntity child;
    private Vec3 stand;
    private Penance penance;
    /** Caught in the act (the penance starts at once) rather than walking up to confess or answering a secret brood. */
    private boolean caughtStart;
    /** Holding still and facing the owner/target while a rule-change or witness reaction plays (no Duty claimed). */
    private boolean answering;
    private boolean finished, resuming, lieSpoken;
    private int speechWait;
    /** Three seconds: how long the owner may look elsewhere while the pet is on its way to them. */
    private static final int GLANCE_AWAY = 60;
    private long unseenSince = -1;
    private String lapseReason;
    /** Whether the one answering the owner bore the brood: only she says "had them in secret"; the father pleads for the little ones. */
    private boolean bearer;

    public ConscienceGoal(YukkuriEntity pet) {
        super(pet);
        this.pet = pet;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override protected boolean eligible() {
        // A running conscience act keeps its own continuation check (stillValid) instead of re-running the start gate.
        return keepRunningOr(() -> {
            var conscience = pet.pet().conscience();
            // A performance the owner's hand interrupted is settled by begin: resumed if it still stands, abandoned if it lapsed meanwhile.
            if (conscience.running() != null) return true;
            if (!pet.duty().mayTake(Duty.Kind.RULES)) return false;
            if (conscience.catchPending() && freeToFreeze()) {
                var guilty = conscience.guiltyOwner();
                if (guilty != null && pet.distanceToSqr(guilty) <= Penance.AUDIENCE_SQ) return true;
            }
            if (broodResponseReady(pet)) return true;
            if (conscience.undiscovered() && conscience.confesses() && conscience.encounter() != null) return true;
            return conscience.answeringRule();
        });
    }

    @Override protected List<Desire> wants() {
        return List.of(Desire.offer("rules", "conscience", null, WANT, 0, Tier.URGENT,
                () -> List.of(pet.blockPosition(), pet.pet().conscience().catchPending(),
                        pet.pet().conscience().answeringRule(), pet.pet().conscience().running() != null),
                () -> "conscience"));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!prepare()) return false;
        beginPrepared();
        return true;
    }

    private boolean prepare() {
        var conscience = pet.pet().conscience();
        var waiting = conscience.running();
        if (waiting != null) {
            // The owner's hand took the body (a stroke runs as its own goal) and let go: the performance goes on from where it was.
            String why = !pet.duty().holds(Duty.Kind.RULES) ? "duty_lapsed" : waiting.lapse();
            if (why == null) {
                owner = waiting.owner();
                resuming = true;
                return true;
            }
            waiting.abandon(why);
            conscience.endedPenance();
            pet.duty().release(Duty.Kind.RULES, Duty.End.YIELDED, why);
        }
        answering = false;
        if (!pet.duty().mayTake(Duty.Kind.RULES)) return false;
        caughtStart = false;
        lieSpoken = false;
        speechWait = 0;
        if (conscience.catchPending() && freeToFreeze()) {
            owner = conscience.guiltyOwner();
            if (owner != null && pet.distanceToSqr(owner) <= Penance.AUDIENCE_SQ) {
                brood = null;
                caughtStart = true;
                return true;
            }
        }
        if (!pet.pet().discovery().open().isEmpty() && pet.pet().isPet()) {
            owner = pet.pet().presentOwner();
            String why;
            if (owner == null) why = "no_owner_present";
            else if (!HumanSight.watching(pet)) why = "owner_not_looking";
            else {
                why = "response_not_ready";
                for (var entry : pet.pet().discovery().open()) {
                    if (entry.verdict() != null || !wantsResponse(entry)) continue;
                    String blocked = style == ArcStyle.CONFESS ? confessBlock() : broodBlock();
                    if (blocked != null) { why = blocked; continue; }
                    if (style == ArcStyle.CONFESS ? !conscience.guiltDue() : !conscience.responseDue()) {
                        why = style == ArcStyle.CONFESS ? "guilt_rising" : "not_due";
                        continue;
                    }
                    if (!conscience.mayApproach(entry)) { why = "approach_cooldown"; continue; }
                    brood = entry;
                    return true;
                }
            }
            GameplayLog.limited(pet, "rules", "arc_wait." + why, 200, "arc waiting reason={} pressure={}", why,
                    Math.round(conscience.guiltPressure() * 100) / 100.0);
        }
        if (conscience.undiscovered() && conscience.confesses()) {
            owner = conscience.encounter();
            if (owner != null) return true;
        }
        if (conscience.answeringRule()) {
            owner = conscience.answerFocus();
            answering = true;
            return true;
        }
        return false;
    }

    /** A catch freezes the pet where it stands, but not mid-meal, mid-carry or in a flight. */
    private boolean freeToFreeze() {
        return !pet.isPassenger() && !pet.life().isSleeping() && pet.life().mealTicks() == 0 && !pet.pet().busy()
                && !pet.family().carry().carrying() && pet.hurtTime == 0 && !BehaviorContinuity.emergency(pet);
    }

    private record Candidate(BadgeConduct.Case brood, ArcStyle style, YukkuriEntity child, boolean bearer) {}

    /** True iff ConscienceGoal can actually claim an open secret-brood response for {@code pet} on this tick. */
    static boolean broodResponseReady(YukkuriEntity pet) {
        if (!pet.pet().isPet() || !pet.duty().mayTake(Duty.Kind.RULES)) return false;
        var open = pet.pet().discovery().open();
        if (open.isEmpty()) return false;
        var owner = pet.pet().presentOwner();
        if (owner == null || !HumanSight.watching(pet)) return false;
        var conscience = pet.pet().conscience();
        for (var entry : open) {
            if (entry.verdict() != null) continue;
            var candidate = candidateFor(pet, owner, entry);
            if (candidate == null) continue;
            String blocked = candidate.style() == ArcStyle.CONFESS ? confessBlock(pet) : broodBlock(pet, candidate.style() == ArcStyle.HIDE);
            if (blocked != null) continue;
            if (candidate.style() == ArcStyle.CONFESS ? !conscience.guiltDue() : !conscience.responseDue()) continue;
            if (conscience.mayApproach(entry)) return true;
        }
        return false;
    }

    /** Why the pet cannot answer its secret brood just now (null when it can): the first of the body's own commitments. */
    private String broodBlock() { return broodBlock(pet, style == ArcStyle.HIDE); }

    private static String broodBlock(YukkuriEntity pet, boolean hide) {
        if (BehaviorContinuity.emergency(pet)) return "emergency";
        if (pet.hurtTime != 0) return "hurt";
        if (pet.isPassenger()) return "passenger";
        if (pet.isLeashed()) return "leashed";
        if (pet.pet().busy()) return "pet_busy";
        if (pet.life().protectsStep()) return "protects_step";
        if (pet.life().hasUrgentNeed()) return "urgent_need";
        if (pet.life().isSleeping()) return "sleeping";
        if (pet.house().active()) return "house";
        if (pet.family().carry().carrying()) return "carrying";
        if (!hide && !pet.family().yieldsToComfort()) return "comfort_task";
        return !hide && pet.family().hasUrgentlyHungryChild() ? "hungry_child" : null;
    }

    /**
     * What stops a confession just now (null when nothing real does): a real danger or hurt, being carried or leashed,
     * critical hunger, a full sleep begun at zero energy, or a real commitment (a locked lesson, trade or exam). A
     * walk-up blocked by the world is retried after the shared cooldown; ordinary errands, looks and meals that are
     * finishing their own step do not hold it. The child's own state is no part of the confession.
     */
    private String confessBlock() { return confessBlock(pet); }

    private static String confessBlock(YukkuriEntity pet) {
        if (BehaviorContinuity.emergency(pet)) return "emergency";
        if (pet.hurtTime != 0) return "hurt";
        if (pet.isPassenger()) return "passenger";
        if (pet.isLeashed()) return "leashed";
        if (pet.pet().busy()) return "pet_busy";
        if (pet.family().carry().carrying()) return "carrying";
        if (pet.life().nutrition() < 30) return "hungry";
        if (pet.life().isSleeping() && pet.life().energy() <= 0) return "asleep";
        return null;
    }

    private boolean wantsResponse(BadgeConduct.Case entry) {
        var candidate = candidateFor(pet, owner, entry);
        if (candidate == null) return false;
        style = candidate.style();
        child = candidate.child();
        bearer = candidate.bearer();
        return true;
    }

    private static Candidate candidateFor(YukkuriEntity pet, LivingEntity owner, BadgeConduct.Case entry) {
        var level = (ServerLevel) pet.level();
        var family = FamilyData.get(level).brood(entry.brood);
        boolean mother = pet.getUUID().equals(family.mother);
        var style = entry.parents.get(mother ? 0 : 1).style();
        if (style == null) return null;
        YukkuriEntity child = null;
        boolean born = false;
        for (var member : family.children) {
            if (!member.born) continue;
            born = true;
            if (!(level.getEntity(member.id) instanceof YukkuriEntity young) || !young.isAlive()) {
                if (style == ArcStyle.HIDE) return null;
                continue;
            }
            if (!young.childhood().shouldStayWithParents()) continue;
            // A confessing parent owns up on its own account: its young's meal or mood is no part of the plea.
            if (style == ArcStyle.CONFESS) continue;
            if (style != ArcStyle.HIDE && (!young.childhood().firstMealDone() || young.life().nutrition() < 30) || young.isPanicking()) return null;
            if (style == ArcStyle.HIDE && (ParentCarry.needsCarry(young) || young.isPassenger()
                    || young.life().isSleeping() || pet.distanceToSqr(young) > 36)) return null;
            if (child == null || pet.distanceToSqr(young) < pet.distanceToSqr(child)) child = young;
        }
        if (!born) return mother && pet.pet().discovery().leavesNest(pet, family) ? new Candidate(entry, style, null, true) : null;
        boolean ok = switch (style) {
            case CONFESS -> true;
            case BOAST, NAIVE -> child != null && pet.distanceToSqr(owner) <= 144;
            case LIE -> child != null && pet.distanceToSqr(child) <= 16;
            case HIDE -> child != null;
        };
        return ok ? new Candidate(entry, style, child, mother) : null;
    }

    private void beginPrepared() {
        var conscience = pet.pet().conscience();
        finished = false;
        lieSpoken = false;
        speechWait = 0;
        lapseReason = null;
        unseenSince = -1;
        if (resuming) {
            resuming = false;
            penance = conscience.running();
            return;
        }
        if (answering) {
            SurfaceApproach.halt(pet);
            return;
        }
        conscience.clearAllHolds("rules");
        boolean long_ = caughtStart || brood == null || style == ArcStyle.CONFESS || style == ArcStyle.BOAST;
        pet.duty().take(Duty.Kind.RULES, long_ ? PENANCE_TICKS : APPROACH_TICKS, 600, caughtStart ? "caught" : brood == null ? "confess" : style.name());
        if (caughtStart) {
            // Stop what it was doing (the song ends at once) and freeze: the penance owns the face, the clip and the line from here.
            pet.dailyLife().stop();
            begin(conscience.openPenance(owner));
            return;
        }
        if (brood == null) return;
        if (style == ArcStyle.LIE || style == ArcStyle.CONFESS || style == ArcStyle.BOAST || style == ArcStyle.NAIVE)
            pet.pet().discovery().beginExchange(pet, brood, APPROACH_TICKS);
        switch (style) {
            case HIDE -> {
                if (child != null) memory().look(child);
                // Join a child that already has cover. A mobile child in the open can follow a short retreat.
                stand = childCovered() ? besideChild()
                        : CoverSearch.escapeStand(pet, owner, 6, at -> screened(at) && (childAt() == null || childAt().distanceToSqr(at) <= 36));
                String hideLine = pet.life().personality().intelligence() < 45 ? "exam_hide_fail" : "sukkiri_hide";
                PetScenes.act(pet, YukkuriAction.SHY, "confused_small", hideLine, 40, owner);
                if (stand == null) finish(Duty.End.FAILED, "no_cover");
            }
            case LIE -> {
                var away = pet.position().scale(2).subtract(child.position());
                pet.getLookControl().setLookAt(away.x, pet.getEyeY(), away.z);
            }
            default -> {}
        }
    }

    private boolean screened(Vec3 at) { return !GlassSight.clearTo(owner, at.add(0, pet.getEyeHeight(), 0)); }

    private CompanionMemory memory() { return pet.component(YukkuriComponents.COMPANION_MEMORY); }

    /** Where she sees the child, or last saw or heard it: behind its cover she knows no more than that. Null when she has no idea. */
    private Vec3 childAt() {
        var known = child == null ? null : memory().entry(child.getUUID());
        return memory().local(known) ? known.lastPos() : null;
    }

    private boolean childCovered() {
        var at = childAt();
        return at != null && !GlassSight.clearTo(owner, at.add(0, child.getEyeHeight(), 0));
    }

    private Vec3 besideChild() {
        return memory().current(child.getUUID()) ? SurfaceApproach.beside(pet, child, 1, .5, BESIDE_CHILD, this::screened)
                : SurfaceApproach.beside(pet, childAt(), 1, this::screened);
    }

    private boolean reachedCover() {
        return screened(pet.position()) && (child == null || pet.distanceToSqr(child) <= BESIDE_CHILD * BESIDE_CHILD
                && pet.hasLineOfSight(child) && childCovered());
    }

    @Override public boolean stillValid() { return (lapseReason = lapse()) == null; }

    /** The condition that ends the goal (logged by {@link #stop}), or null while it goes on. */
    private String lapse() {
        if (answering) return pet.pet().conscience().answeringRule() ? null : "answer_ended";
        if (!pet.duty().holds(Duty.Kind.RULES)) return "duty_released";
        if (penance != null) return penance.lapse();
        if (brood != null) {
            if (brood.verdict() != null) return "verdict_given";
            String blocked = style == ArcStyle.CONFESS ? confessBlock() : broodBlock();
            if (blocked != null) return "not_free:" + blocked;
            if (!pet.pet().ownedBy(owner.getUUID())) return "owner_changed";
            if (!owner.isAlive() || owner.level() != pet.level()) return "owner_gone";
            if (pet.distanceToSqr(owner) > 256) return "owner_away";
            // One that hides or lies turns away from the owner of its own accord: not seeing them then ends nothing.
            if (style != ArcStyle.HIDE && style != ArcStyle.LIE && !watched()) return "owner_not_looking";
            if (child != null && (!child.isAlive() || child.level() != pet.level())) return "child_gone";
            if (child != null && (style != ArcStyle.HIDE && child.life().nutrition() < 30 || child.isPanicking())) return "child_in_need";
            return null;
        }
        if (!pet.pet().conscience().undiscovered()) return "found_out";
        if (!pet.pet().canWelcomeOwner()) return "not_calm";
        if (pet.distanceToSqr(owner) > 36) return "owner_far";
        if (!watched()) return "owner_not_looking";
        return pet.hasLineOfSight(owner) ? null : "no_line";
    }

    /** The owner looks at the pet, or looked away only a moment ago (a player turning the camera does not cancel the walk up to them). */
    private boolean watched() {
        long now = pet.level().getGameTime();
        if (Senses.sees(pet, owner)) {
            unseenSince = -1;
            return true;
        }
        if (unseenSince < 0) unseenSince = now;
        return now - unseenSince < GLANCE_AWAY;
    }

    private void begin(Penance running) {
        penance = running;
        pet.pet().conscience().startedPenance(running);
    }

    @Override public Step advance() {
        if (answering) {
            var focus = pet.pet().conscience().answerFocus();
            if (focus != null && focus.isAlive()) {
                SurfaceApproach.halt(pet);
                SurfaceApproach.face(pet, SurfaceApproach.yaw(pet.position(), focus.position()));
                pet.getLookControl().setLookAt(focus, 30, 30);
            }
            return pet.pet().conscience().answeringRule() ? Step.RUNNING : Step.DONE;
        }
        if (!pet.duty().holds(Duty.Kind.RULES)) return Step.DONE;
        stepBody();
        return finished ? Step.DONE : Step.RUNNING;
    }

    private void stepBody() {
        if (penance != null) {
            penance.tick();
            if (penance.finished()) finish(Duty.End.DONE, penance.outcome());
            return;
        }
        if (brood != null && style == ArcStyle.LIE && !lieSpoken) {
            SurfaceApproach.halt(pet);
            var away = pet.position().scale(2).subtract((child != null ? child : owner).position());
            pet.getLookControl().setLookAt(away.x, pet.getEyeY(), away.z);
            long free = pet.nextSpeech(2, owner);
            if (free > pet.level().getGameTime()) {
                GameplayLog.limited(pet, "rules", "arc_wait.speech_gap", 100, "arc waiting reason=speech_gap until={} owner={}", free, owner.getUUID());
                return;
            }
            if (say(YukkuriAction.TURN, "confused_small", "sukkiri_lie", null)) {
                lieSpoken = true;
                stand = CoverSearch.escapeStand(pet, child, 3, Set.of());
                if (stand == null) finish(Duty.End.DONE, "denial_ended");
            } else if (++speechWait >= 80) {
                finish(Duty.End.DONE, "denial_unvoiced");
            }
            return;
        }
        if (brood != null && (style == ArcStyle.HIDE || style == ArcStyle.LIE)) {
            if (style == ArcStyle.HIDE && child != null) memory().look(child);
            boolean sheltered = style == ArcStyle.HIDE && reachedCover();
            if (style == ArcStyle.HIDE && !sheltered && childCovered() && childAt().distanceToSqr(stand) > BESIDE_CHILD * BESIDE_CHILD) {
                // She sees (or hears) that the child moved on behind its cover: she hides beside it there.
                var beside = besideChild();
                if (beside != null) stand = beside;
            }
            var result = sheltered ? SurfaceApproach.Result.ARRIVED
                    : SurfaceApproach.retreatResult(pet, stand, style == ArcStyle.HIDE ? owner : child, .9);
            if (result == SurfaceApproach.Result.ARRIVED) {
                if (style == ArcStyle.HIDE && !sheltered) {
                    finish(Duty.End.FAILED, "cover_lost");
                    return;
                }
                GameplayLog.event(pet, "rules", "arc arrived style={} brood={} screened={}", style, brood.brood,
                        !GlassSight.clearTo(owner, pet.getEyePosition()));
                finish(Duty.End.DONE, "arrived");
            } else if (result == SurfaceApproach.Result.BLOCKED) finish(Duty.End.FAILED, "unreachable");
            return;
        }
        if (pet.distanceToSqr(owner) <= 2.25) {
            var conscience = pet.pet().conscience();
            if (brood == null) {
                conscience.caught("confession");
                begin(Penance.confession(pet, owner, conscience.guiltRule(), conscience.guiltRuleEnum(), "rule_confess", () -> {}));
                return;
            }
            if (style == ArcStyle.CONFESS || style == ArcStyle.BOAST || style == ArcStyle.NAIVE) {
                SurfaceApproach.halt(pet);
                // The opening line must be sayable now: a mother that spoke a moment ago (greeting the owner on the way) stands
                // facing them until the speech gap is over, instead of giving the exchange up. The goal's own lapse rules still end it.
                long free = pet.nextSpeech(2, owner);
                if (free > pet.level().getGameTime()) {
                    if (style != ArcStyle.NAIVE) conscience.awaitAnswer(owner);
                    pet.getLookControl().setLookAt(owner, 30, 30);
                    GameplayLog.limited(pet, "rules", "arc_wait.speech_gap", 100, "arc waiting reason=speech_gap until={} owner={}", free, owner.getUUID());
                    return;
                }
                if (style == ArcStyle.NAIVE) {
                    if (say(YukkuriAction.JOY_JUMP, "happy", "sukkiri_naive", child) || ++speechWait >= 80)
                        finish(Duty.End.DONE, "met_owner");
                    return;
                }
                String event = style == ArcStyle.BOAST ? "sukkiri_boast" : bearer ? "confess" : "confess_mate";
                var shownChild = child;
                var opening = style == ArcStyle.BOAST
                        ? Penance.boast(pet, owner, shownChild, "secret_brood", HouseRule.NO_SUKKIRI,
                                () -> pet.pet().discovery().boasted(pet, owner, shownChild))
                        : Penance.confession(pet, owner, "secret_brood", HouseRule.NO_SUKKIRI, event,
                                () -> pet.pet().discovery().admitted(pet, owner));
                if (opening.voiced()) {
                    spoke(event);
                    begin(opening);
                    return;
                }
                opening.abandon("unvoiced");
            }
            finish(Duty.End.DONE, "met_owner");
        } else {
            var stand = SurfaceApproach.beside(pet, owner, 1, .5, 1.5);
            if (stand == null || SurfaceApproach.walkResult(pet, stand, owner, .8) == SurfaceApproach.Result.BLOCKED)
                finish(Duty.End.FAILED, "unreachable");
        }
    }

    private boolean say(YukkuriAction action, String face, String event, LivingEntity look) {
        if (!PetScenes.say(pet, action, face, event, look, owner)) return false;
        spoke(event);
        return true;
    }

    private void spoke(String event) {
        GameplayLog.event(pet, "rules", "arc spoke={} brood={} owner={}", event, brood.brood, owner.getUUID());
        pet.pet().discovery().spoke(pet, brood, style, owner,
                (style == ArcStyle.NAIVE || style == ArcStyle.BOAST) && child != null ? child.getUUID() : null);
    }

    private void finish(Duty.End end, String reason) {
        finished = true;
        var conscience = pet.pet().conscience();
        if (brood != null) conscience.approachEnded(brood);
        // Only a confession retries on the short walk-up cooldown; every other response keeps the old long rest.
        if (brood == null || style != ArcStyle.CONFESS) conscience.reacted();
        pet.duty().release(Duty.Kind.RULES, end, reason);
    }

    @Override public void end(String reason) {
        pet.pet().conscience().endAwait();
        if (answering) {
            answering = false;
            owner = null;
            SurfaceApproach.stopWalking(pet);
            return;
        }
        var conscience = pet.pet().conscience();
        if (!finished && penance != null && penance.ownerHand() && lapseReason == null) {
            // Taken by the owner's own hand: the performance, the duty and the brood exchange stay as they are until it lets go.
            GameplayLog.event(pet, "rules", "conscience goal suspended for the owner's hand mode={} owner={}",
                    caughtStart ? "caught" : brood == null ? "confess" : style, owner.getUUID());
            penance = null;
            SurfaceApproach.stopWalking(pet);
            return;
        }
        String why = finished ? "finished" : lapseReason != null ? lapseReason : "preempted";
        if (!finished) {
            // An end that was not the goal's own: say which continue-condition (or which higher goal) took it, and change what
            // the next start sees so the same encounter is not retried unchanged.
            GameplayLog.event(pet, "rules", "conscience goal ended reason={} mode={} owner={}", why,
                    caughtStart ? "caught" : brood == null ? "confess" : style, owner == null ? null : owner.getUUID());
            if (penance != null) penance.abandon(why);
            if (brood != null) conscience.approachEnded(brood);
            if (lieSpoken) conscience.reacted(); // the denial has been said, only the step away was cut short
        }
        if (brood != null) pet.pet().discovery().endApproach(pet);
        conscience.endedPenance();
        penance = null;
        brood = null;
        stand = null;
        child = null;
        caughtStart = false;
        lieSpoken = false;
        speechWait = 0;
        SurfaceApproach.stopWalking(pet);
        pet.duty().release(Duty.Kind.RULES, Duty.End.YIELDED, why);
    }
}
