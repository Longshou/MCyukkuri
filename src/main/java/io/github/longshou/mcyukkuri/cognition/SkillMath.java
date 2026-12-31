package io.github.longshou.mcyukkuri.cognition;

public final class SkillMath {
    private static final int[] THRESHOLDS = {0, 2, 5, 9};
    private static final int BINARY = 2;
    public static final int TALENTED = 85;
    private static final double[] CAN = {.15, .55, .80, .95};

    private SkillMath() {}

    public enum Attempt { DONE, CLUMSY, DEFIED }

    public static int grade(int points, boolean graded) {
        if (!graded) return points >= BINARY ? 1 : 0;
        for (int grade = THRESHOLDS.length - 1; grade > 0; grade--) {
            if (points >= THRESHOLDS[grade]) return grade;
        }
        return 0;
    }

    public static int pointsForGrade(int grade, boolean graded) {
        return graded ? THRESHOLDS[grade] : grade * BINARY;
    }

    public static double can(int grade) {
        return CAN[grade];
    }

    /** How much of what it is told an ability can use: nothing for the dullest, all of it from an ordinary mind up. */
    public static double grasp(int intelligence) {
        return Math.clamp((intelligence - 5) / 40.0, 0, 1);
    }

    public static double will(double patient, int stress, int neglect, double obedience) {
        return Math.clamp(.30 + .60 * patient + .20 * (obedience - .5) - .004 * stress - .003 * neglect, .10, 1);
    }

    public static Attempt attempt(double can, double will, double canRoll, double willRoll) {
        if (canRoll >= can) return Attempt.CLUMSY;
        return willRoll >= will ? Attempt.DEFIED : Attempt.DONE;
    }

    /** The mean of the four potentials: what an examiner remarks on, never a condition. */
    public static int talent(int intelligence, int selfControl, int friendliness, int attachment) {
        return Math.round((intelligence + selfControl + friendliness + attachment) / 4f);
    }

    public static int capBase(int intelligence) {
        return 3 + (intelligence >= 75 ? 1 : 0);
    }

    public static int capCeiling(int intelligence) {
        return 3 + intelligence / 15;
    }

    public static int capAfterCount(int cap, int counted, int ceiling) {
        return counted == cap + 1 && counted <= ceiling ? counted : cap;
    }
}
