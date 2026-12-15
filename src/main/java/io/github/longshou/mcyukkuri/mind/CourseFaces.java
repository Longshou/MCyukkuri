package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Kind;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Stage;
import java.util.ArrayList;
import java.util.List;

/**
 * The faces of an emotion course stage, and how the individual's own character picks between them. Pure data: no entity types.
 * {@code lean} is the 0-1 reading of the mood's trait (FaceRules.lean: sad by attachment and weak self-control, fear by timidity,
 * anger by a short temper, joy by friendliness). Each row is {@code ROW(kind, stage, usual face, other face, cut)}: from {@code cut}
 * up (a negative cut: down to its size) the individual shows the other face. scripts/check_face_fit.py reads these rows, so any two faces
 * that can follow each other (one stage to the next, the last to {@link #TAIL}) must keep the eye rule or pass a closed-eye face.
 */
final class CourseFaces {
    private CourseFaces() {}

    private record Row(Kind kind, Stage stage, String usual, String other, float cut) {}

    /** From this lean on the individual shows the stronger look of a stage; a lingering one keeps crying longer; a bold one stays wary. */
    static final float STRONG = .7f, LINGERING = .55f, BOLD = .3f;

    /** The one-step look a course ends on, when its last stage paints a face, instead of snapping from that face to neutral. */
    static final String TAIL = FaceRules.ladderFace("course_tail");

    /** The stage rows of the registry ladders ({@code course_rows} of transitions.json): kind, stage, usual face, other face (or none). */
    private static final Row[] ROWS = rows();

    private static Row[] rows() {
        var out = new ArrayList<Row>();
        for (var item : FaceRules.ladder("course_rows").getAsJsonArray()) {
            var row = item.getAsJsonArray();
            var kind = Kind.valueOf(row.get(0).getAsString());
            var stage = Stage.valueOf(row.get(1).getAsString());
            // The character cut: a peak shows its stronger look from STRONG (a terror: from down to BOLD, the bold stay wary), an easing from LINGERING.
            float cut = stage == Stage.EASING ? LINGERING : kind == Kind.TERROR ? -BOLD : STRONG;
            out.add(new Row(kind, stage, row.get(2).getAsString(), row.get(3).isJsonNull() ? null : row.get(3).getAsString(), cut));
        }
        return out.toArray(new Row[0]);
    }

    /**
     * The recovery ladder of a discipline aftermath (F 6.1: cry, side sob, small teary smile / shy closed smile, full joy), one rung per
     * kindness at most ({@code recovery}). scripts/check_face_fit.py reads it: every adjacent pair keeps the eye rule or passes a
     * closed-eye face.
     */
    static final List<String> LADDER = FaceRules.ladderList("recovery");

    /**
     * The face a scold in a row opens with: the first by character (brows pressed down to endure it, or shrinking teary), the second
     * breaks down crying, the third and every later one is the flattened sob. Each follows the one before within the eye rule.
     */
    static String scolded(int beat, boolean shrinks) {
        var scold = FaceRules.ladderObject("scold");
        return scold.get(beat <= 1 ? shrinks ? "shrink" : "brace" : beat == 2 ? "break" : "sob").getAsString();
    }

    /** The blow that lands on a pet still cowed by a scold: it bursts into a wail instead of starting the fright again. */
    static final String CRY_OUT = FaceRules.ladderFace("cry_out");

    /** A scold on a body that was just happy: a dazed blank (it does not understand) or a dawning shame (it does). */
    static String contrast(boolean understands) { return FaceRules.ladderObject("contrast").get(understands ? "understands" : "blank").getAsString(); }

    /** The first kindness in the low: it freezes, not sure what this means, before the ladder starts to climb. */
    static final String DAZED = FaceRules.ladderFace("dazed");

    /** The face a trigger's own reaction opens a course with (its onset). */
    static String onset(Kind kind) {
        Row row = row(kind, Stage.ONSET);
        return row != null ? row.usual : of(kind, Stage.PEAK, 0, true);
    }

    /** The face of a stage for an individual of this lean; null: the stage owns none. */
    static String face(Kind kind, Stage stage, float lean) {
        if (stage == Stage.NONE) return null;
        Row row = row(kind, stage);
        if (row == null) return stage == Stage.ONSET ? of(kind, Stage.PEAK, lean, true) : null;
        if (row.other == null) return row.usual;
        boolean other = row.cut < 0 ? lean <= -row.cut : lean >= row.cut;
        return other ? row.other : row.usual;
    }

    /**
     * A weak, untargeted fright (thunder, a lost puff bout, a startle): its onset keeps the character's onset look (horrified
     * for the timid, surprise for the bold), its peak is only wary (afraid for every character) and its easing is dry
     * (confused_small, no tears where the full fright would keep a timid body crying).
     */
    static String weakFright(Stage stage, float lean) {
        return switch (stage) {
            case ONSET -> face(Kind.TERROR, Stage.ONSET, lean);
            case PEAK -> face(Kind.TERROR, Stage.PEAK, BOLD);
            case EASING -> face(Kind.TERROR, Stage.EASING, BOLD);
            default -> face(Kind.TERROR, stage, lean);
        };
    }

    private static Row row(Kind kind, Stage stage) {
        for (var row : ROWS) if (row.kind == kind && row.stage == stage) return row;
        return null;
    }

    private static String of(Kind kind, Stage stage, float lean, boolean usualOnly) {
        Row row = row(kind, stage);
        if (row == null) return null;
        if (usualOnly || row.other == null) return row.usual;
        boolean other = row.cut < 0 ? lean <= -row.cut : lean >= row.cut;
        return other ? row.other : row.usual;
    }

    /** How sorrow shows on an individual that grieves a death in sight, or waits for kin it lost: restrained, tearful or openly crying. */
    static String sorrow(float lean) {
        var sorrow = FaceRules.ladderList("sorrow");
        return sorrow.get(lean >= STRONG ? 0 : lean >= LINGERING ? 1 : 2);
    }
}
