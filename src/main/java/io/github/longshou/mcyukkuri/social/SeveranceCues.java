package io.github.longshou.mcyukkuri.social;

import java.util.UUID;

/** What a parent's severance verdict gives off to those who can see or hear it; an add-on that runs the verdict supplies it (DomainHooks). */
public final class SeveranceCues {
    /** Read-only public cue of an ongoing overload verdict being spoken aloud by a parent. */
    public record ActiveVerdict(UUID child, SeveranceVerdict.Verdict verdict, long startedAt, int beatTicks) {}
    /** Read-only public cue of a parent's answer to an interceding sibling's plea. */
    public record SiblingAnswerCue(UUID sibling, SeveranceReaction.ParentStepInAnswer answer, long at) {}

    private SeveranceCues() {}
}
