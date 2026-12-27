package io.github.longshou.mcyukkuri.body;

/** Pure physiological rule for one long-term condition (no Minecraft dependencies). */
public interface ConditionRule {
    record Inputs(float nutrition, float energy, boolean sleeping, boolean predator, boolean deficient, boolean fineCareBoost) {}
    record FoodEvent(boolean grassLike, boolean scrap, boolean waste, boolean fineOrTreat) {}

    String id();

    /** Load change per real minute (1200 loaded ticks). Negative heals, positive accumulates. */
    float deltaPerMinute(Inputs in);

    /** Instant load change from one swallowed portion, given the current load and spec. */
    default float foodDelta(float currentLoad, FoodEvent food, Inputs in, ConditionData.Spec spec) { return 0f; }
}
