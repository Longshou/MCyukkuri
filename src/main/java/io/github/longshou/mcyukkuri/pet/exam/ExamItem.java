package io.github.longshou.mcyukkuri.pet.exam;

import io.github.longshou.mcyukkuri.cognition.SkillMath;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.CommandMath;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What each badge is examined in. The exam only sets the scene; how it goes comes from what the pet does every day. */
public enum ExamItem {
    /** Every exam opens with the candidate saying its name. */
    NAME(null), OWNER(BadgeGrade.BRONZE), COME(BadgeGrade.BRONZE), STAY(BadgeGrade.BRONZE),
    COUNT(BadgeGrade.SILVER), POINT(BadgeGrade.SILVER), SNACK(BadgeGrade.SILVER),
    TABLE(BadgeGrade.GOLD), GUESTS(BadgeGrade.GOLD);

    public static final int APPLES = 5;

    /** How an item went: at once, on the second try, or not at all. */
    public enum Mark {
        PASS, RETRY, MISS;
        public String key() { return name().toLowerCase(Locale.ROOT); }
    }

    /** How well a pet would do today, for its owner to see before signing up. */
    public enum Readiness {
        NO, SHAKY, READY;
        public String key() { return name().toLowerCase(Locale.ROOT); }
    }

    /** What the exam can see of a pet; {@code counts}: how far it gets when it counts the exam's apples. */
    public record Pupil(int obedience, int selfControl, int boldness, int intelligence, double dread, double tie, double will,
                        int waiting, int readHand, int counting, int counts, int foodGuard, int greeting) {}

    private static final ExamItem[] ALL = values();
    private final BadgeGrade grade;

    ExamItem(BadgeGrade grade) { this.grade = grade; }

    public String key() { return name().toLowerCase(Locale.ROOT); }

    public static List<ExamItem> of(BadgeGrade target) {
        var items = new ArrayList<ExamItem>();
        for (var item : ALL) if (item.grade == target) items.add(item);
        if (!items.isEmpty()) items.addFirst(NAME);
        return items;
    }

    /** The chance that one try at this item comes off. */
    public double chance(Pupil p) {
        return switch (this) {
            case NAME, OWNER -> 1;
            case COME -> 1 - CommandMath.defiance(p.obedience, p.boldness, p.dread, p.tie);
            case STAY -> 1 - CommandMath.straying(p.obedience, p.selfControl, p.waiting);
            case COUNT -> p.counts >= APPLES ? SkillMath.can(p.counting) * p.will : 0;
            case POINT -> p.readHand == 0 ? 0 : SkillMath.can(p.readHand) * SkillMath.grasp(p.intelligence) * p.will;
            case SNACK -> SkillMath.can(p.waiting) * SkillMath.grasp(p.intelligence) * p.will;
            case TABLE -> p.foodGuard >= 2 ? 1 : 0;
            case GUESTS -> p.greeting >= 2 ? 1 : 0;
        };
    }

    /** Over the two tries an item gives. */
    public Readiness readiness(Pupil pupil) {
        double miss = 1 - chance(pupil), passes = 1 - miss * miss;
        return passes >= .8 ? Readiness.READY : passes >= .3 ? Readiness.SHAKY : Readiness.NO;
    }

    /** The readiness of each item of this badge in two bits apiece, for a menu's data slot. */
    public static int pack(BadgeGrade target, Pupil pupil) {
        int packed = 0, shift = 0;
        for (var item : of(target)) {
            packed |= item.readiness(pupil).ordinal() << shift;
            shift += 2;
        }
        return packed;
    }

    public static Readiness unpack(int packed, int index) { return Readiness.values()[packed >> 2 * index & 3]; }
}
