package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;

/** Narrow bridge to the entity's read-only gameplay observations and synchronized presentation setters. */
public interface PresentationAccess {
    YukkuriEntity owner();
    PresentationGoals.Running runningGoals();
    YukkuriAction requestedAction();
    int reactionTicks();
    /** The hold tier of the running reaction or of the face it left (a LONG face is a long hold, see FaceRules). */
    FaceRules.Tier reactionTier();
    String reactionEvent();
    String reactionExpression();
    /** The row a semantic performance selected for the running reaction ("" when the dialogue event chooses it). */
    String reactionMoment();
    /** The face the REACTION rank offers now ("" when none, or a decorative reaction yielding to a declared activity face). */
    String reactionFace();
    /** The held or calming face of a finished reaction ("" when none; see {@link FaceRules}). */
    String lingerFace();
    void behavior(String behavior);
    void animation(YukkuriAction action);
    void animationId(String animation);
    void animationStart(long tick);
    void expression(String expression);
}
