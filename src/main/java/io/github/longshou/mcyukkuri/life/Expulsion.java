package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;

/**
 * The one end every witnessed theft shares: the thief is marked off the ground it took from and runs from the guard.
 * The guard's own visible manner (frown, warning, chase, kick) belongs to the guard's own layer; this only makes sure
 * the theft itself ends and the stolen item leaves with the thief in its mouth.
 */
public final class Expulsion {
    public static boolean perceived(YukkuriEntity thief, YukkuriEntity guard) {
        return Senses.perceives(thief, guard.getEyePosition(), null, Cue.REBUKE) != null;
    }

    /** {@code site} is the food source or stand the guard defended. */
    public static void driveOff(YukkuriEntity thief, LivingEntity guard, BlockPos site) {
        // A carrier is already bolting out of the doorway. A second flight would interrupt that escape; a raider that is not
        // outmatched ignores an ordinary keeper's warning altogether.
        if (thief.life().raidDen() == null) thief.life().avoidField(site);
        else if (thief.life().drivenFromRaid(guard instanceof YukkuriEntity peer ? peer : null)) return;
        thief.status().reactions().threat().warnedBy(guard);
    }

    private Expulsion() {}
}
