package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.mind.EmotionCourse.Kind;
import io.github.longshou.mcyukkuri.mind.Sweetness.Channel;

/** Real causes of unease or relief, independent of dialogue and facial presentation. */
public enum EmotionEvent {
    FAMILY_DEATH(30, 600, "family_died", null, Channel.LOSS),
    BIRTH_LOSS(30, 600, "birth_lost", null, Channel.LOSS),
    ACCESSORY_LOST(15, 600, "lost_accessory", new Course(Kind.GRIEF, .5f), Channel.LOSS),
    /** Driven off, shunned, turned away on leaving: a lasting hurt, anger or sorrow by temperament (a null kind). */
    SOCIAL_HURT(8, 600, "settlement_hurt", new Course(null, .3f)),
    /** Turned out of a home or family: the unease of {@link #SOCIAL_HURT} alone; the course starts after it has left ({@code Departure#feltLoss}), never on the turn. */
    OUSTED(8, 600, "settlement_hurt"),
    /** Kin dying in its sight; only an origin marker of {@link EmotionCourse#dyingKin}, which sets its strength by closeness. */
    KIN_DYING(0, 0, "kin_dying"),
    /** A treasure or keepsake taken from it; only an origin marker of {@link EmotionCourse#robbed}, resolved when the doll is back in its mouth. */
    TREASURE_STOLEN(0, 0, "treasure_stolen"),
    /** Its owner's scold, slight, blow or punished penance; only an origin marker of {@link EmotionCourse#disciplined} (the aftermath and its recovery ladder). */
    DISCIPLINED(0, 0, "disciplined"),
    SUBMITTED(8, 600, "settlement_submit"),
    WOUND_DISTRESS(4, 600, "wounded", new Course(Kind.TERROR, .3f), Channel.PAIN),
    /** Seeing another body hurt: the fright of {@link #WOUND_DISTRESS} without its pain (the witness channel is classified with the witness package). */
    WITNESSED_WOUND(4, 600, "wounded", new Course(Kind.TERROR, .3f)),
    FRIGHTENED(3, 600, "afraid", new Course(Kind.TERROR, .2f), Channel.TERROR),
    /** A word that wounds (the owner's 「讨厌」): the same startle as {@link #FRIGHTENED}, felt as humiliation. */
    INSULTED(5, 600, "insulted", new Course(Kind.TERROR, .2f), Channel.HUMILIATION),
    SEPARATED(5, 1200, "lost_parent", new Course(Kind.GRIEF, .5f), Channel.LOSS),
    REJECTED(3, 600, "unrecognized"),
    CHILLED(2, 600, "cold"),
    COLD_TREATMENT(2, 600, "cold"),
    SOLE_BURN(8, 600, "sole_burned", new Course(Kind.TERROR, .4f), Channel.PAIN),
    BITTER_TASTE(3, 300, "bitter"),
    ACCESSORY_RETURNED(-20, 0, "returned_accessory", new Course(Kind.JOY, 1)),
    TREATED(-4, 200, "treated"),
    NUZZLED(-4, 200, "nuzzle_done"),
    COMFORTED(-3, 200, "gentle"),
    PRAISED(-3, 200, "lesson_praised", new Course(Kind.JOY, .25f)),
    LEISURE_COMPLETED(-2, 400, "leisure_done"),
    PLAYED(-2, 400, "toy", new Course(Kind.JOY, .2f));

    /** {@code kind} null: the kind of {@link EmotionCourse#wronged} for this individual's temperament. */
    record Course(Kind kind, float power) {}

    /** The loss whose course this relief resolves (the cause is gone, not merely out-felt), or null. */
    EmotionEvent resolves() {
        return this == ACCESSORY_RETURNED ? ACCESSORY_LOST : null;
    }

    final float delta;
    final int cooldown;
    // Explicit identities: equal values do not imply a shared cooldown; the two cold causes do share it.
    final String bucket;
    final Course course;
    /** The acute channel of a shock (it then sweetens, and habituates instead of waiting out the cooldown), or null for an unclassified cause. */
    final Channel channel;

    EmotionEvent(float delta, int cooldown, String bucket) {
        this(delta, cooldown, bucket, null);
    }
    EmotionEvent(float delta, int cooldown, String bucket, Course course) {
        this(delta, cooldown, bucket, course, null);
    }
    EmotionEvent(float delta, int cooldown, String bucket, Course course, Channel channel) {
        this.delta = delta; this.cooldown = cooldown; this.bucket = bucket; this.course = course; this.channel = channel;
    }
    public float delta() { return delta; }
}
