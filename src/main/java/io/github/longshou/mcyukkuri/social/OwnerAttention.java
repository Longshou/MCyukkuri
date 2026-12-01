package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

/**
 * The owner gives one pet a stroke: a cue only housemates close enough to see it (or hear it) perceive, each of whom answers by its
 * own numbers ({@link YukkuriSocial#jealousOf}). A housemate that did not perceive it does not know the hand was busy elsewhere.
 */
public final class OwnerAttention {
    /** Housemates are jealous only this close to the stroked pet. */
    public static final double CLOSE = 6;

    private OwnerAttention() {}

    /** The owner strokes {@code attended}: every housemate of the same owner that perceives it gets to answer. */
    public static void attends(YukkuriEntity attended, Player owner) {
        if (!(attended.level() instanceof ServerLevel level) || !attended.pet().ownedBy(owner.getUUID())) return;
        for (var witness : Senses.witnesses(level, attended.getEyePosition(), null, Cue.OWNER_ATTENDS, attended)) {
            var housemate = witness.body();
            if (!housemate.pet().ownedBy(owner.getUUID()) || housemate.distanceTo(attended) > CLOSE) continue;
            housemate.social().jealousOf(attended, owner);
        }
    }
}
