package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.mind.EmotionCourse.Kind;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Stage;
import java.util.List;

/**
 * The faces of an emotion course stage, and how the individual's own character picks between them. Pure data: no entity types.
 * {@code lean} is the 0-1 reading of the mood's trait (FaceTier.lean: sad by attachment and weak self-control, fear by timidity,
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
    static final String TAIL = "satisfied";

    private static final Row[] ROWS = {
        new Row(Kind.GRIEF, Stage.PEAK, "teary", "cry", STRONG),
        new Row(Kind.GRIEF, Stage.EASING, "side_teary", "teary", LINGERING),
        new Row(Kind.GRIEF, Stage.FADING, "pursed", null, 0),
        new Row(Kind.PARTING, Stage.PEAK, "teary", "cry", STRONG),
        new Row(Kind.PARTING, Stage.EASING, "side_teary", "teary", LINGERING),
        new Row(Kind.TERROR, Stage.PEAK, "horrified", "surprise", -BOLD),
        new Row(Kind.TERROR, Stage.EASING, "confused_small", "teary", LINGERING),
        new Row(Kind.TERROR, Stage.FADING, "confused_small", null, 0),
        new Row(Kind.RAGE, Stage.PEAK, "angry", "angry_stare", STRONG),
        new Row(Kind.RAGE, Stage.EASING, "down_angry", null, 0),
        new Row(Kind.RAGE, Stage.FADING, "hmph", null, 0),
        new Row(Kind.JOY, Stage.PEAK, "happy", "open_smile", STRONG),
        new Row(Kind.JOY, Stage.EASING, "closed_smile", null, 0),
    };

    /**
     * The recovery ladder of a discipline aftermath (F 6.1: 痛哭 → 侧泪抽泣 → 含泪小微笑 / 腼腆闭眼笑 → 彻底恢复开心), one rung per kindness
     * at most. scripts/check_face_fit.py reads it: every adjacent pair keeps the eye rule or passes a closed-eye face.
     */
    static final List<String> LADDER = List.of("cry", "side_teary", "teary_smile", "closed_smile", "open_smile", "happy");

    /**
     * The face a scold in a row opens with: the first by character (brows pressed down to endure it, or shrinking teary), the second
     * breaks down crying, the third and every later one is the flattened sob. Each follows the one before within the eye rule.
     */
    static String scolded(int beat, boolean shrinks) {
        return beat <= 1 ? shrinks ? "teary_frown" : "endure" : beat == 2 ? "open_cry" : "squeezed_cry_tears";
    }

    /** The blow that lands on a pet still cowed by a scold: it bursts into a wail instead of starting the fright again. */
    static final String CRY_OUT = "open_cry";

    /** A scold on a body that was just happy: a dazed blank (it does not understand) or a dawning shame (it does). */
    static String contrast(boolean understands) { return understands ? "ashamed" : "confused_small"; }

    /** The first kindness in the low: it freezes, not sure what this means, before the ladder starts to climb. */
    static final String DAZED = "confused_small";

    /** The face a trigger's own reaction opens a course with (its onset). */
    static String onset(Kind kind) { return of(kind, Stage.PEAK, 0, true); }

    /** The face of a stage for an individual of this lean; null: the stage owns none. */
    static String face(Kind kind, Stage stage, float lean) {
        return stage == Stage.NONE ? null : of(kind, stage == Stage.ONSET ? Stage.PEAK : stage, lean, stage == Stage.ONSET);
    }

    private static String of(Kind kind, Stage stage, float lean, boolean usualOnly) {
        for (var row : ROWS) {
            if (row.kind != kind || row.stage != stage) continue;
            if (usualOnly || row.other == null) return row.usual;
            boolean other = row.cut < 0 ? lean <= -row.cut : lean >= row.cut;
            return other ? row.other : row.usual;
        }
        return null;
    }

    /** How sorrow shows on an individual that grieves a death in sight, or waits for kin it lost: restrained, tearful or openly crying. */
    static String sorrow(float lean) {
        return lean >= STRONG ? "cry" : lean >= LINGERING ? "teary" : "side_teary";
    }
}
