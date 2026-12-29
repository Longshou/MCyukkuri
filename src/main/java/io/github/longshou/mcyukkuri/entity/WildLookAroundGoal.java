package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.family.FamilyLife.Stage;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.perception.VigilanceMath;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.EnumSet;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

/**
 * Between strolls, an idle wild body in the open looks around now and then: the existing {@code look_around} clip is itself the
 * visible warning, and widens {@link io.github.longshou.mcyukkuri.perception.Vigilance} for whoever plays it (project design,
 * user 2026-12-05 张望=警戒). The head sweeps to both sides while it plays (user 2026-12-07: watching lengthens sight ahead, so
 * turning is how it covers more directions). Priority 9, the same as {@link RoamingGoal}: a running stroll is never interrupted
 * by this, and this fills the idle gaps between strolls instead (registered first, so a look that is due goes before the next stroll). Pets, predators, house bodies, babies, the sleeping, the needy and anyone
 * already doing something else never play it from here (other goals may still play {@code look_around} for their own reasons
 * and gain vigilance from it just the same, see {@code docs/features/behavior-and-mind.md}).
 */
public final class WildLookAroundGoal extends Goal {
    private static final String CLIP = "look_around";
    private static final int LENGTH = ClipMarkers.of(CLIP).length();
    private final YukkuriEntity animal;
    /** Earliest tick the next look-around may start; -1 means not yet rolled. */
    private long nextAt = -1;
    /** The tick this play started, or -1 while not playing. */
    private long startedAt = -1;
    /** Where the head pointed when the look began (degrees), and which side it swings to first (+1 or -1). */
    private float baseYaw;
    private int side;

    public WildLookAroundGoal(YukkuriEntity animal) {
        this.animal = animal;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public String activity() { return startedAt >= 0 ? Behaviors.WILD_LOOK_AROUND : null; }

    private boolean eligible() {
        return animal.status().identity().wild() && !animal.profile().dangerToYukkuri() && !animal.profile().houseBody()
                && !animal.isPassenger() && !animal.isInWaterOrBubble() && animal.onGround()
                && animal.family().stage() != Stage.BABY && !animal.life().isSleeping() && !animal.body().dying()
                && !animal.life().hasUrgentNeed() && !animal.body().weak() && !animal.family().active()
                && !animal.isCommandPlaying() && !animal.operations().active() && !animal.isPanicking()
                // A body already answering a threat (struck and fleeing, watching, hiding) never pauses to look around:
                // this is for the idle calm it shares priority 9 with, not a body already reacting to real danger.
                && !animal.status().reactions().threat().responding()
                && animal.life().mealTicks() == 0
                // A body in a reaction clip or holding an addressee look is not scanning: idle scanning yields to the addressed listener.
                && animal.reactionAction() == null
                && !animal.holdingAddressLook();
    }

    @Override public boolean canUse() {
        long now = animal.level().getGameTime();
        if (nextAt < 0) nextAt = now + 20 + animal.getRandom().nextInt(100); // initial stagger: ambushes can still land before the first scan
        return now >= nextAt && eligible();
    }

    @Override public boolean canContinueToUse() {
        return startedAt >= 0 && animal.level().getGameTime() - startedAt < LENGTH && eligible();
    }

    /** The next look-around is due now (a staged scene; the goal still waits for the body to be idle and eligible). */
    public void dueNow() { nextAt = 0; }

    @Override public void start() {
        startedAt = animal.level().getGameTime();
        baseYaw = animal.getYHeadRot();
        side = animal.getRandom().nextBoolean() ? 1 : -1;
        animal.getNavigation().stop();
        var personality = animal.life().personality();
        GameplayLog.limited(animal, "threat", "look_around", 100, "look around sweep=+-{} period={} first={}",
                Math.round(VigilanceMath.sweepAmplitude(personality.boldness())), VigilanceMath.sweepPeriod(personality.boldness()),
                side > 0 ? "right" : "left");
    }

    /** The head sweeps to both sides of where it started, so the forward watch triangle (Sight#watching) covers more directions than one fixed gaze; the body follows the head. */
    @Override public void tick() {
        animal.getNavigation().stop();
        int elapsed = (int) (animal.level().getGameTime() - startedAt);
        double yaw = baseYaw + VigilanceMath.sweepOffset(elapsed, animal.life().personality().boldness(), side);
        var at = animal.getEyePosition().add(Vec3.directionFromRotation(0, (float) yaw).scale(8));
        animal.getLookControl().setLookAt(at.x, at.y, at.z);
    }

    @Override public void stop() {
        long now = animal.level().getGameTime();
        var personality = animal.life().personality();
        nextAt = now + VigilanceMath.idleInterval(personality.boldness(), animal.mind().unease());
        startedAt = -1;
    }
}
