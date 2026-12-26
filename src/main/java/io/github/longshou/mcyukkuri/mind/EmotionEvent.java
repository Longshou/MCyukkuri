package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.mind.EmotionCourse.Kind;
import io.github.longshou.mcyukkuri.mind.Sweetness.Channel;
import java.util.UUID;

/** Real causes of unease or relief, independent of dialogue and facial presentation. */
public enum EmotionEvent {
    FAMILY_DEATH(30, 600, "family_died", null, Channel.LOSS),
    BIRTH_LOSS(30, 600, "birth_lost", null, Channel.LOSS),
    ACCESSORY_LOST(15, 600, "lost_accessory", new Course(Kind.GRIEF, .5f), Channel.LOSS),
    /** Driven off, shunned, turned away on leaving: a lasting hurt, anger or sorrow by temperament (a null kind). */
    SOCIAL_HURT(8, 600, "settlement_hurt", new Course(null, .3f), Channel.HUMILIATION),
    /** Turned out of a home or family: the unease of {@link #SOCIAL_HURT} alone; the course starts after it has left ({@code Departure#feltLoss}), never on the turn. */
    OUSTED(8, 600, "settlement_hurt", null, Channel.LOSS),
    /** Kin dying in its sight; only an origin marker of {@link EmotionCourse#dyingKin}, which sets its strength by closeness. */
    KIN_DYING(0, 0, "kin_dying"),
    /** A death or loss mourned through {@link EmotionCourse#mourn}; only an origin marker, so the bond-depth bands (brief/deep) apply to this course and no other grief. */
    KIN_LOST(0, 0, "kin_lost"),
    /** A treasure, keepsake or food of its own taken from it; only an origin marker of {@link EmotionCourse#robbed} and {@link EmotionCourse#standsUpTo}. */
    TREASURE_STOLEN(0, 0, "treasure_stolen"),
    /** Its owner's scold, slight, blow or punished penance; only an origin marker of {@link EmotionCourse#disciplined} (the aftermath and its recovery ladder). */
    DISCIPLINED(0, 0, "disciplined"),
    /** Origin of the fright of being thrown from a capsizing vessel. */
    CAPSIZED(0, 0, "capsized"),
    SUBMITTED(8, 600, "settlement_submit", null, Channel.HUMILIATION),
    WOUND_DISTRESS(4, 600, "wounded", new Course(Kind.TERROR, .3f), Channel.PAIN),
    /** Seeing another body hurt: the fright of {@link #WOUND_DISTRESS} without its pain (felt through the witness channel, which needs it awake). */
    WITNESSED_WOUND(4, 600, "wounded", new Course(Kind.TERROR, .3f), Channel.WITNESS),
    FRIGHTENED(3, 600, "afraid", new Course(Kind.TERROR, .2f), Channel.TERROR),
    /** A word that wounds (the owner's 「讨厌」): the same startle as {@link #FRIGHTENED}, felt as humiliation. */
    INSULTED(5, 600, "insulted", new Course(Kind.TERROR, .2f), Channel.HUMILIATION),
    SEPARATED(5, 1200, "lost_parent", new Course(Kind.GRIEF, .5f), Channel.DREAD),
    REJECTED(3, 600, "unrecognized", null, Channel.HUMILIATION),
    CHILLED(2, 600, "cold", null, Channel.PAIN),
    COLD_TREATMENT(2, 600, "cold", null, Channel.HUMILIATION),
    SOLE_BURN(8, 600, "sole_burned", new Course(Kind.TERROR, .4f), Channel.PAIN),
    BITTER_TASTE(3, 300, "bitter", null, Channel.PAIN),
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
    // Explicit identities: equal values do not imply a shared habituation bucket; the two cold causes do share it.
    final String bucket;
    final Course course;
    /** The acute channel of a positive cause (a shock: it habituates by its bucket), or null for a relief or a marker. */
    final Channel channel;

    /** An origin marker of a course: it writes no unease, so it never reaches {@link MindLife#impulse} (its time constant would be 0). */
    boolean marker() { return delta == 0 && cooldown == 0; }
    /** The habituation time constant in ticks: half the cooldown for a shock. A relief keeps its cooldown; 0 is a relief that is never damped. */
    int tau() { return delta > 0 ? cooldown / 2 : cooldown; }
    /** Keyed by who caused it: one hand's blow or word habituates apart from another's, and every relief by its giver; the rest (loss, fright, cold) habituates as one act. */
    boolean byActor() { return delta < 0 || this == WOUND_DISTRESS || this == INSULTED; }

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

    /** Unease magnitude of a physical wound of {@code loss} health: flick (0.5) -> 3, strike (1.5) -> 5, heavy (>= 2.5) -> 7. */
    public static float woundMagnitude(float loss) { return 3f + 4f * Sweetness.ramp(loss, .5f, 2.5f); }
    /** Same-tick event id for a wound: human blows share {@code owner_act:} with fright/reprimand; non-human attackers use {@code hit:}; null stays ungrouped. */
    public static String woundEventId(boolean human, UUID attacker, long now) {
        if (attacker == null) return null;
        return (human ? "owner_act:" : "hit:") + attacker + ":" + now;
    }
    /** Shared same-tick dedupe id for all witness reports of the same attacker blow (scuffle, attack, wound). */
    public static String witnessEventId(UUID attacker, long now) {
        String base = woundEventId(false, attacker, now);
        return base == null ? null : "witness:" + base;
    }
    /** Scales a witnessed harm event by injury severity ({@code loss} HP) and bond {@code closeness} (0..1) to the victim. */
    public static float witnessScale(float loss, float closeness) {
        float harm = .5f + .5f * Sweetness.ramp(loss, .5f, 3f);
        float bond = .35f + .65f * Math.clamp(closeness, 0f, 1f);
        return Math.clamp(harm * bond, .1f, 1f);
    }
}
