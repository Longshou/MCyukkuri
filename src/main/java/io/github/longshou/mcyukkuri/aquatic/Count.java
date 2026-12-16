package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.Headcount;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.UUID;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * She finds one child missing (her count against what she perceives, {@link Headcount}) and shows it: a look round, the worry on her
 * face, a call; then, if it does not answer, she chooses by her own numbers (attachment, how much the child cannot do for itself,
 * the pressure of her day, self-control): stand and call a while longer, go and look where she last saw or heard it, or go on without
 * it with a look back. An answer settles it at once (where it answered from, or in its own home); the choice is spent, never repeated
 * on the same facts: a child that did not come is not waited for again, a place already looked at is not walked to again, and only
 * the child's own evidence (an answer, a cry from another place, coming to her side) opens its account again. Afloat she cannot walk
 * to it: deciding to look means the bank first (the shore pull reads the headcount).
 */
final class Count implements Intent {
    private enum Stage { LOOK, NOTICE, CALL, DECIDE, WALKED, FINISH, END }

    private static final int LOOK_TICKS = 40, REACT_TICKS = 30, BACK_TICKS = 60, DEADLINE = 6000;

    private final YukkuriEntity owner;
    private final UUID target;
    private final Headcount.Basis basis;
    private final DoubleSupplier pressure;
    private final Runnable onEnd;
    private final long started;
    private Stage stage;

    Count(YukkuriEntity owner, UUID target, Headcount.Basis basis, DoubleSupplier pressure) {
        this(owner, target, basis, pressure, () -> {});
    }

    Count(YukkuriEntity owner, UUID target, Headcount.Basis basis, DoubleSupplier pressure, Runnable onEnd) {
        this.owner = owner;
        this.target = target;
        this.basis = basis;
        this.pressure = pressure;
        this.onEnd = onEnd;
        started = owner.level().getGameTime();
        // the child she has already decided to go to is not looked for round the corner again
        stage = basis == Headcount.Basis.SEEK ? Stage.DECIDE : Stage.LOOK;
    }

    @Override public String id() { return "count_young"; }
    @Override public long deadline() { return started + DEADLINE; }
    @Override public Commitment commitment() { return Commitment.SOFT; }
    @Override public boolean satisfied() { return stage == Stage.END; }
    @Override public List<Method> methods() { return List.of(Plan.of("count", this::derive)); }

    @Override public void ended(IntentRunner.Result result) {
        endCall();
        // a search that began and was cut short (no way to the place, the walk refused) is looked at no more: she goes on
        if (result != IntentRunner.Result.DONE && result != IntentRunner.Result.INTERRUPTED && stage == Stage.WALKED && headcount().unresolved(target))
            giveUp();
        onEnd.run();
    }

    private Headcount headcount() { return owner.family().headcount(); }

    private YukkuriEntity child() { return owner.level() instanceof ServerLevel level && level.getEntity(target) instanceof YukkuriEntity y && y.isAlive() ? y : null; }

    private boolean afloat() { return owner.isPassenger(); }

    private List<Supplier<Step>> derive() {
        // found (she perceived it again since she began) or settled: nothing more to do about it; one she decided to go to is found only
        // at its side (seen from afar, she still walks to it), counted as she arrives
        if (stage == Stage.WALKED) headcount().refresh();
        if (stage != Stage.LOOK && stage != Stage.END && (!headcount().unresolved(target)
                || !headcount().seeking(target) && headcount().sightedSince(target, started))) stage = Stage.END;
        return switch (stage) {
            case LOOK -> look();
            case NOTICE -> notice();
            case CALL -> call(headcount().lastSeen(target), owner.family().beckonPatience(), Stage.DECIDE);
            case DECIDE -> decide();
            case WALKED -> call(headcount().lastSeen(target), owner.family().beckonPatience(), Stage.FINISH);
            case FINISH -> { giveUp(); yield done(); }
            case END -> done();
        };
    }

    /** A step that ends the intent on the next tick (its facts are already settled). */
    private List<Supplier<Step>> done() {
        stage = Stage.END;
        return List.of(() -> new Step.Wait(() -> true, 1, null));
    }

    /** She turns toward where she last saw or heard it and looks round before she believes it. */
    private List<Supplier<Step>> look() {
        stage = Stage.NOTICE;
        var at = headcount().lastSeen(target);
        long until = owner.level().getGameTime() + LOOK_TICKS;
        return List.of(() -> at == null || afloat() ? null : new Step.Do(new Face(SurfaceApproach.yaw(owner.position(), Vec3.atCenterOf(at)))),
                () -> new Step.Wait(() -> owner.level().getGameTime() >= until, LOOK_TICKS + 20, Behaviors.CALL_LISTEN));
    }

    /** The look is over: if it is still missing she shows it (the worry follows her attachment) and calls. */
    private List<Supplier<Step>> notice() {
        headcount().refresh();
        if (!headcount().unresolved(target)) return done();
        var tally = headcount().tally();
        headcount().noticed(target, tally.missing().isEmpty() ? List.of(target) : tally.missing(), basis);
        int attachment = owner.life().personality().attachment();
        // Noticing a missing child need not interrupt a farewell to another child.
        var feeling = owner.mind().feeling();
        var facts = Facts.of("wait_family").band(attachment >= 50 ? "attached" : "detached");
        // A stronger recent fright can keep the course slot while the silent farewell is still on her face.
        boolean farewell = owner.reactingTo("") && EmotionCourse.onsetFace(EmotionCourse.Kind.PARTING).equals(owner.presentedFace());
        if (farewell || feeling.kind() == EmotionCourse.Kind.PARTING && !feeling.fading()) {
            if (Performances.play(owner, "sad.search_child", facts))
                owner.beat("notice_young", facts.line());
        } else if (Performances.play(owner, "fear.young_missing_notice", facts)) {
            owner.beat("notice_young", facts.line());
        }
        stage = basis == Headcount.Basis.CRY ? Stage.DECIDE : Stage.CALL;
        long until = owner.level().getGameTime() + REACT_TICKS;
        return List.of(() -> new Step.Wait(() -> owner.level().getGameTime() >= until, REACT_TICKS + 20, Behaviors.CALL_UNANSWERED));
    }

    /** Calls the child through the shared family call until it answers or her patience is spent. */
    private List<Supplier<Step>> call(BlockPos at, int ticks, Stage next) {
        stage = next;
        var child = child();
        if (child == null) return leaveBehind();
        long until = owner.level().getGameTime() + ticks;
        return List.of(() -> {
            owner.family().beginBeckon(child);
            return new Step.Wait(() -> {
                if (headcount().seeking(target) ? !headcount().unresolved(target) : headcount().sightedSince(target, started)) return endCall();
                // an answer to this call (a round has begun since beginBeckon), not the last one's
                if (owner.family().beckonRounds() > 0 && owner.family().beckonAnswered(child)) {
                    endCall();
                    headcount().answered(target, child.blockPosition(), child.family().atHome());
                    return true;
                }
                if (!child.isAlive() || owner.level().getGameTime() >= until) return endCall();
                owner.family().beckon(child);
                return false;
            }, ticks + 40, afloat() ? Behaviors.BOAT_CALL : Behaviors.CALL_LISTEN);
        });
    }

    private boolean endCall() {
        owner.family().endBeckon();
        return true;
    }

    private List<Supplier<Step>> decide() {
        var child = child();
        // one she decided to go to (or that answered from somewhere else) is gone to, afloat once the bank is under her feet
        if (headcount().seeking(target)) return afloat() ? done() : search();
        if (child == null) return leaveBehind();
        var decision = headcount().decide(child, pressure.getAsDouble());
        return switch (decision.choice()) {
            // stands where she is and calls on; the next decision cannot be a wait again
            case WAIT -> call(headcount().lastSeen(target), decision.waitTicks(), Stage.DECIDE);
            case SEARCH -> {
                if (headcount().lastSeen(target) == null) yield leaveBehind();
                headcount().seek(target);
                yield afloat() ? done() : search();
            }
            case LEAVE -> leaveBehind();
        };
    }

    /** A real walk to where she last saw or heard it, then a call there. */
    private List<Supplier<Step>> search() {
        var at = headcount().lastSeen(target);
        var stand = at == null ? null : SurfaceApproach.floor(owner, Vec3.atBottomCenterOf(at));
        if (stand == null) return leaveBehind();
        stage = Stage.WALKED;
        Performances.play(owner, "fear.search_family", Facts.of("search_family"));
        GameplayLog.event(owner, "family", "headcount search child={} at={}", target, at);
        return List.of(() -> SurfaceApproach.arrived(owner, stand) ? null : new Step.Do(new Walk(stand)));
    }

    /** She goes on without it, with a look back at where she last saw it: tearful when attached, a cold glance otherwise. */
    private List<Supplier<Step>> leaveBehind() {
        stage = Stage.FINISH;
        var at = headcount().lastSeen(target);
        boolean attached = owner.life().personality().attachment() >= 50;
        Performances.play(owner, "sad.search_gave_up", Facts.of(attached ? "give_up_search" : "").band(attached ? "attached" : "cold"));
        long until = owner.level().getGameTime() + BACK_TICKS;
        return List.of(() -> at == null || afloat() ? null : new Step.Do(new Face(SurfaceApproach.yaw(owner.position(), Vec3.atCenterOf(at)))),
                () -> new Step.Wait(() -> owner.level().getGameTime() >= until, BACK_TICKS + 20, Behaviors.CALL_UNANSWERED));
    }

    private void giveUp() {
        headcount().leave(target, "gave_up", false, 0);
    }
}
