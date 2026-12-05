package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.family.FamilyLife.Stage;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.perception.VigilanceMath;
import java.util.EnumSet;
import net.minecraft.world.entity.ai.goal.Goal;

/**
 * Between strolls, an idle wild body in the open looks around now and then: the existing {@code look_around} clip is itself the
 * visible warning, and widens {@link io.github.longshou.mcyukkuri.perception.Vigilance} for whoever plays it (project design,
 * user 2026-12-05 张望=警戒). Priority 9, the same as {@link RoamingGoal}: a running stroll is never interrupted by this, and
 * this fills the idle gaps between strolls instead. Pets, predators, house bodies, babies, the sleeping, the needy and anyone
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
                && animal.life().mealTicks() == 0;
    }

    @Override public boolean canUse() {
        long now = animal.level().getGameTime();
        if (nextAt < 0) nextAt = now + 20 + animal.getRandom().nextInt(100); // initial stagger: ambushes can still land before the first scan
        return now >= nextAt && eligible();
    }

    @Override public boolean canContinueToUse() {
        return startedAt >= 0 && animal.level().getGameTime() - startedAt < LENGTH && eligible();
    }

    @Override public void start() {
        startedAt = animal.level().getGameTime();
        animal.getNavigation().stop();
    }

    @Override public void tick() { animal.getNavigation().stop(); }

    @Override public void stop() {
        long now = animal.level().getGameTime();
        var personality = animal.life().personality();
        nextAt = now + VigilanceMath.idleInterval(personality.boldness(), animal.mind().unease());
        startedAt = -1;
    }
}
