package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;

/**
 * The two things a hand that crushes a body changes about the faces it would show anyway (body.md): nothing it is made to say or feel shows as anger there, and
 * a mouth set against the pain opens in the end. Every other face stays with its own source (PresentationArbiter, OperationLife). No Minecraft imports.
 */
public final class HeldPain {
    private HeldPain() {}

    /** How long (ticks) a bold body keeps its mouth shut against the pain before the hard squeeze opens it: the more self-control, the longer. */
    static int bitten(int selfControl) { return 30 + Math.round(.7f * Math.clamp(selfControl, 0, 100)); }

    /** The face of the struggle of a body squeezed for {@code ticks}. */
    static String struggling(boolean gritsTeeth, int selfControl, int ticks) {
        return gritsTeeth && ticks < bitten(selfControl) ? "squeezed_frown" : "squeezed_sob";
    }

    /** The face of an answer given in a hand that has hurt it, while {@code shown} is on its face (null: none yet): an angry one is not shown, the pain on it goes on; "" for the hold's own face. */
    public static String answered(String answer, String shown) {
        if (!defiant(answer)) return answer;
        return family(shown).equals("sad") || family(shown).equals("fear") ? shown : "";
    }

    /** Anger, scorn and boredom are one family of the face registry; the eyes a blow shuts are filed with them and are none of these. */
    static boolean defiant(String face) { return family(face).equals("anger") && !face.equals(StateOverrides.face("struck.knock")); }

    private static String family(String face) {
        var classified = PresentationFit.RULES.faces().get(face);
        return classified == null ? "" : classified.family();
    }
}
