package io.github.longshou.mcyukkuri.pet;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.mind.Sweetness;

/**
 * How a pet answers repeated "ask how it is" ({@code 问近况}) clicks within a short span (docs/features/pets-and-shop.md).
 * Pure: {@link PetCare#ask} reads the pet's live stats and its {@code "ask"} damping bucket through {@link Sweetness} and plays the chosen
 * timed clip, face and line. A harmless check-in adds no unease.
 */
public final class AskRepeat {
    /** Fade of the {@code "ask"} damping bucket in ticks (15 s): past ~30 s {@code hBefore} falls below {@link #HABITUATION_FLOOR}. */
    public static final int BUCKET_TAU = 300;
    /** Minimum bucket habituation ({@code hBefore}) for an ask to count as a repeat rather than a fresh check-in. */
    public static final float HABITUATION_FLOOR = .15f;
    /** Bucket fatigue ({@code fBefore}) floor shifted by patience ({@code 0.14..0.38}: 2nd click impulsive, 3rd middling, 4th patient). */
    public static final float FATIGUE_BASE = .14f, FATIGUE_PATIENT = .24f;
    /** Bucket fatigue after this click from which the repeat deepens ({@code thinking -> teary_smile}, {@code SHY/teary_frown -> TREMBLE/afraid}). */
    public static final float HEAVY_FATIGUE = .55f;
    /** Minimum winning score for either repeat branch; below it the pet falls back to its plain mood answer. */
    public static final double SCORE_FLOOR = .42;

    public enum Kind { PLAIN, WORRY, FEAR }

    /** The pet's live numbers for the branch choice: temperament fractions (0-1), owner closeness, owner tie/dread (0-1), unease (0-100) and recent discipline/exposure. */
    public record Subject(double caring, double timid, double patient, int closeness, double tie,
                          double dread, float unease, boolean chastened, boolean exposed) {}

    /** Chosen branch, timed clip, declared face, designed dialogue event, interim fallback event (until lines land) and whether the repeat is heavy. */
    public record Reply(Kind kind, YukkuriAction clip, String face, String event, String fallback, boolean heavy) {
        public static final Reply PLAIN = new Reply(Kind.PLAIN, null, "", "", "", false);
    }

    private AskRepeat() {}

    /** Whether this click follows close enough behind the last and crosses the pet's patience floor. */
    public static boolean eligible(Sweetness.Damp damp, double patient) {
        return damp.hBefore() >= HABITUATION_FLOOR && damp.fBefore() >= FATIGUE_BASE + FATIGUE_PATIENT * patient;
    }

    /** Whether this repeat has climbed into the heavier tier (reads {@link Sweetness#FATIGUE_STEP} rather than hard-coding a step). */
    public static boolean heavy(Sweetness.Damp damp) {
        return Math.min(1f, damp.fBefore() + Sweetness.FATIGUE_STEP) >= HEAVY_FATIGUE;
    }

    /** Score for worrying about the owner: fond, close and bound pets that do not dread their owner and are not heavily uneasy or chastened. */
    public static double worryScore(Subject s) {
        return (.45 * s.caring() + .35 * ramp(s.closeness(), 10, 45) + .20 * s.tie())
                * Math.max(0, 1 - 1.2 * s.dread())
                * (1 - .5 * ramp(s.unease(), 45, 80))
                * (s.chastened() ? .5 : 1.0);
    }

    /** Score for fearing it did something wrong: dread of the owner, timidity, unease, or recent discipline/exposure. */
    public static double fearScore(Subject s) {
        return .45 * s.dread() + .35 * s.timid() + .25 * ramp(s.unease(), 20, 70)
                + (s.chastened() || s.exposed() ? .25 : 0);
    }

    /** Decides the answer to this ask given the {@code "ask"} bucket damping read and the pet's current stats. */
    public static Reply decide(Sweetness.Damp damp, Subject subject) {
        if (!eligible(damp, subject.patient())) return Reply.PLAIN;
        double worry = worryScore(subject), fear = fearScore(subject);
        if (Math.max(worry, fear) < SCORE_FLOOR) return Reply.PLAIN;
        boolean heavy = heavy(damp);
        if (worry >= fear) {
            return new Reply(Kind.WORRY, YukkuriAction.SWAY, heavy ? "teary_smile" : "thinking",
                    "ask_repeat_worry", "mood_good", heavy);
        }
        return new Reply(Kind.FEAR, heavy ? YukkuriAction.TREMBLE : YukkuriAction.SHY,
                heavy ? "afraid" : "teary_frown", "ask_repeat_fear", "afraid", heavy);
    }
}
