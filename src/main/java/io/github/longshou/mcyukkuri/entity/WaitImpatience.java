package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.WaitImpatienceRule;

/**
 * Shared forced-wait impatience beat: one MEDIUM performance (fidget/look-around clip, impatient face, impatient line) scaled by
 * the individual's patience ({@link WaitImpatienceRule}). Used by both {@code PlayLife} waiting and {@link Encounter} lane waits.
 */
public final class WaitImpatience {
    public record Performed(String line) {}

    private WaitImpatience() {}

    /** Tick within {@code waitBudget} at which {@code entity} shows impatience. */
    public static int triggerTick(YukkuriEntity entity, int waitBudget) {
        return WaitImpatienceRule.triggerTick(entity.life().personality().temperament().patient(), waitBudget);
    }

    /** Whether the beat's line would be said now: the own gap is over and no neighbour's turn holds the floor (else it is said later, unseen by the beat). */
    public static boolean audible(YukkuriEntity entity) {
        return entity.quiet() && entity.nextSpeech(2) <= entity.level().getGameTime();
    }

    /** Plays the impatience beat as a MEDIUM reaction (never displaces a LONG hold, bound clip, or urgent reaction). */
    public static Performed perform(YukkuriEntity entity) {
        String band = WaitImpatienceRule.band(entity.life().personality().temperament().patient());
        var facts = Facts.of("").band(band);
        if (!Performances.play(entity, "anger.wait_impatient", facts)) return null;
        String line = band.equals("patient") ? "wait_quiet" : "wait_impatient";
        boolean spoken = entity.speakCue(line);
        return new Performed(spoken ? line : "none");
    }
}
