package io.github.longshou.mcyukkuri.entity.presentation;

import java.util.ArrayList;
import java.util.List;

/**
 * The valence of a face id, and the faces it calms through. Pure data: no entity types. A calming face never leaves the mood of the
 * face it follows (a cry never calms into a smile), so a hold that ends cannot show a mixed "cry eyes, smiling mouth" look.
 */
public enum FaceMood {
    SAD, ANGRY, FEAR, JOY,
    /** The one authored mixed face (teary_smile): a leaver's farewell, a vow, a grief closing. It has no calming path. */
    BITTERSWEET,
    NEUTRAL;

    public static FaceMood of(String face) {
        var family = FaceLadders.family(face);
        return family == null ? NEUTRAL : switch (family) {
            case "sad" -> SAD;
            case "anger" -> ANGRY;
            case "fear" -> FEAR;
            case "joy" -> JOY;
            case "bittersweet" -> BITTERSWEET;
            default -> NEUTRAL;
        };
    }

    /** The line style that matches a shown face, so what a body says agrees with its face: angry faces speak proud, sad or
     *  frightened faces timid, every other face plain. */
    public static String lineStyle(String face) {
        return switch (of(face)) {
            case ANGRY -> "proud";
            case SAD, FEAR -> "timid";
            default -> "plain";
        };
    }

    /**
     * The rung of a face on the one scale of how good it looks to feel, -1 (a wail) to 1 (beaming); a face off the scale is plain (0).
     * {@link FaceGate} reads it to keep a face from rising far above the low a body has just been through. The registry owns the rung.
     */
    public static float valence(String face) { return FaceLadders.rung(face); }

    /**
     * The faces a hold calms through after it ends, in order (empty: none; mild faces have no calmer one), from the {@code calming}
     * ladder of the registry data. Anger passes through a lowered brow and, after a LONG hold, a sulk. Every id is in every model's
     * selectable set (unit-tested), and every consecutive pair keeps the eye rule of standards/yukkuri-library/FACE-MOTION.md or passes
     * through a closed-eye face (scripts/check_face_fit.py reads these rows).
     */
    public static List<String> calming(String face, FaceTier.Tier tier) {
        for (var row : CALMING) {
            if (!row.faces.contains(face)) continue;
            return tier == FaceTier.Tier.LONG && row.extended != null ? row.extended : row.steps;
        }
        return List.of();
    }

    private record Calming(List<String> faces, List<String> steps, List<String> extended) {}

    /** The calming rows of the registry ladders ({@code calming} of transitions.json). */
    private static final List<Calming> CALMING = calmingRows();

    private static List<Calming> calmingRows() {
        var rows = new ArrayList<Calming>();
        for (var item : FaceLadders.node("calming").getAsJsonArray()) {
            var row = item.getAsJsonObject();
            rows.add(new Calming(FaceLadders.strings(row.getAsJsonArray("faces")), FaceLadders.strings(row.getAsJsonArray("steps")),
                    row.has("long") ? FaceLadders.strings(row.getAsJsonArray("long")) : null));
        }
        return List.copyOf(rows);
    }
}
