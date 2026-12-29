package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;

/** Narrow bridge to the entity's read-only gameplay observations and synchronized presentation setters. */
public interface PresentationAccess {
    YukkuriEntity owner();
    PresentationGoals.Running runningGoals();
    YukkuriAction requestedAction();
    int reactionTicks();
    String reactionEvent();
    String reactionExpression();
    /** The row a semantic performance selected for the running reaction ("" when the dialogue event chooses it). */
    String reactionMoment();
    /** The face the REACTION rank offers now ("" when none, or a decorative reaction yielding to a declared activity face). */
    String reactionFace();
    /** The held face of a finished reaction ("" when none; see {@link FaceRules}). */
    String lingerFace();
    /** Whether the running reaction or row is still inside its admit-time lead-in before its own face begins. */
    boolean inLead();
    /** Whether the running reaction is a fixed physical reflex whose face ignores discomfort overrides. */
    default boolean reactionReflex() { return false; }
    /** Whether the running reaction is a decorative flourish that may yield at once. */
    default boolean reactionDecorative() { return false; }
    /** Game tick on which the running reaction started (-1 when unknown). */
    default long reactionStartedAt() { return -1; }
    void behavior(String behavior);
    void animation(YukkuriAction action);
    void animationId(String animation);
    void animationStart(long tick);
    void expression(String expression);
}
