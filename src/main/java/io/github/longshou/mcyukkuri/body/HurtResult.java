package io.github.longshou.mcyukkuri.body;

/** One accepted vanilla hit (or shell deflection) and its actual health loss; secondary consumers never deal that damage again. */
public record HurtResult(boolean accepted, float loss, BodyPart part, BodyFood.Bite food, BodyWound wound, boolean shell) {
    public static final HurtResult REJECTED = new HurtResult(false, 0, null, BodyFood.Bite.EMPTY, null, false);
    public static final HurtResult SHELL = new HurtResult(true, 0, null, BodyFood.Bite.EMPTY, null, true);

    public HurtResult(boolean accepted, float loss, BodyPart part, BodyFood.Bite food) {
        this(accepted, loss, part, food, null, false);
    }

    public HurtResult(boolean accepted, float loss, BodyPart part, BodyFood.Bite food, BodyWound wound) {
        this(accepted, loss, part, food, wound, false);
    }
}
