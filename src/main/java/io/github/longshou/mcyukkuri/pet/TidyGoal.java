package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.world.entity.item.ItemEntity;

/**
 * A pet that has learnt it tidies up by itself: in a quiet moment it carries a forgotten thing in its yard to a box it was shown
 * ({@link Tidying}). It also ends what the owner's finger began when the hand is already down.
 */
public final class TidyGoal extends DriveGoal {
    private final YukkuriEntity pet;
    private ItemEntity found;

    public TidyGoal(YukkuriEntity pet) {
        super(pet);
        this.pet = pet;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private Tidying tidying() { return pet.pet().care().tidying(); }

    private boolean free() {
        var life = pet.life();
        return pet.pet().isPet() && !pet.pet().busy() && !ExamSession.running(pet) && !pet.pet().care().commands().active() && !life.hasUrgentNeed()
                && !life.isSleeping() && life.mealTicks() == 0 && !pet.isLeashed() && !pet.isPassenger() && !pet.operations().active()
                && !BehaviorContinuity.emergency(pet);
    }

    @Override protected boolean eligible() {
        if (!free()) return false;
        if (tidying().active()) return true;
        if (found == null || !tidying().takes(found)) found = tidying().find();
        return found != null;
    }

    @Override protected List<Desire> wants() {
        var tidying = tidying();
        boolean ordered = tidying.ordered(), carrying = tidying.carrying();
        double want = ordered ? 70 : TidyMath.want(pet.pet().obedience(), pet.life().personality().temperament().attached(), carrying);
        return List.of(Desire.offer("pet", "tidy", null, want, 0, ordered ? Tier.URGENT : Tier.ORDINARY,
                () -> List.of(pet.blockPosition(), carrying), () -> "tidy ordered=" + ordered));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var thing = found;
        found = null;
        return tidying().active() || thing != null && tidying().takes(thing) && tidying().setOut(thing);
    }

    @Override public Step advance() {
        var tidying = tidying();
        if (!tidying.active()) return Step.DONE;
        boolean ordered = tidying.ordered();
        switch (tidying.step()) {
            case GOING -> { return Step.RUNNING; }
            case HOLDING -> {
                if (tidying.useKnownBox()) return Step.RUNNING;
                tidying.abort("hand_down");
            }
            case PUT -> {
                Performances.play(pet, "joy.tidy_done", Facts.of("tidy_done"));
                if (!ordered) {
                    pet.pet().lessons().performed(Ability.TIDYING, true);
                    pet.pet().care().habit();
                }
            }
            case LAID -> Performances.play(pet, "neutral.tidy_beside", Facts.of("tidy_beside"));
            case ATE, FAILED -> { }
        }
        return Step.DONE;
    }

    @Override public void end(String reason) {
        found = null;
        tidying().abort("goal_" + reason);
    }

    public String activity() { return tidying().active() ? Behaviors.PET_TIDY : null; }
}
