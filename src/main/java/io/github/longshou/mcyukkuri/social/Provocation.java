package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.world.entity.Entity;

/**
 * The one emitter of a directed puff (or an equal threat display such as a declared sanction, a scorn or a theft): the emitter shows its own
 * puff, then calls {@link #puffAt}, which asks the shared perception layer whether the target saw or heard it ({@link Cue#PUFF}) and, only if
 * so, hands it to the target's {@link PeerDefense#receive} answer. A puffed yukkuri never ignores it by friendliness: it answers by its own
 * stats ({@link PuffAnswer}). A target that did not perceive it (facing away, out of range, asleep) does not know it happened. A person
 * has no answer to give, so a puff at a person only shows.
 */
public final class Provocation {
    private Provocation() {}

    /**
     * A taunt (a gloat over what was taken) aimed at {@code victim}: only a body that saw or heard it ({@link Cue#INSULT}) answers, by its
     * own stats ({@link PeerDefense#taunted}). Returns the answer id, or "none" when it did not perceive it or could not answer.
     */
    public static String tauntAt(YukkuriEntity source, YukkuriEntity victim) {
        if (source.level().isClientSide || victim == source) return "none";
        if (Senses.perceives(victim, source.getEyePosition(), null, Cue.INSULT) == null) {
            GameplayLog.limited(source, "social", "taunt_unperceived", 200, "taunt not perceived target={}", victim.getUUID());
            return "none";
        }
        return victim.groupInteraction().defense().taunted(source);
    }

    /** Returns the target's answer id ({@link PuffAnswer.Answer#id()}), or "none" when the target is not a yukkuri, did not perceive the puff or could not answer. */
    public static String puffAt(YukkuriEntity source, Entity target) {
        if (source.level().isClientSide || !(target instanceof YukkuriEntity victim) || victim == source) return "none";
        if (Senses.perceives(victim, source.getEyePosition(), null, Cue.PUFF) == null) {
            GameplayLog.limited(source, "social", "puff_unperceived", 200, "puff not perceived target={}", target.getUUID());
            return "none";
        }
        return victim.groupInteraction().defense().receive(source);
    }
}
