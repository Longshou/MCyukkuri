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
     * A jeer (a gloat over what was taken) at {@code victim}: a sound, so only a body that hears it ({@link Senses#hears}, {@link Cue#INSULT})
     * answers, and it answers as it answers a puff ({@link PeerDefense#receive}: the same eligibility, cooldown and answers by its own stats),
     * except that a flinch or cry shows the jeer's own performance. Returns the answer id, or "none".
     */
    public static String jeerAt(YukkuriEntity source, YukkuriEntity victim) {
        if (!Senses.hears(victim, source.getEyePosition(), null, Cue.INSULT)) {
            GameplayLog.limited(source, "social", "jeer_unheard", 200, "jeer not heard target={}", victim.getUUID());
            return "none";
        }
        GameplayLog.event(victim, "social", "jeer heard source={}", source.getUUID());
        TauntPee.trySpray(source, victim);
        return victim.groupInteraction().defense().receive(source, true);
    }

    /** Returns the target's answer id ({@link PuffAnswer.Answer#id()}), or "none" when the target is not a yukkuri, did not perceive the puff or could not answer. */
    public static String puffAt(YukkuriEntity source, Entity target) {
        if (source.level().isClientSide || !(target instanceof YukkuriEntity victim) || victim == source) return "none";
        if (Senses.perceives(victim, source.getEyePosition(), null, Cue.PUFF) == null) {
            GameplayLog.limited(source, "social", "puff_unperceived", 200, "puff not perceived target={}", target.getUUID());
            return "none";
        }
        return victim.groupInteraction().defense().receive(source, false);
    }
}
