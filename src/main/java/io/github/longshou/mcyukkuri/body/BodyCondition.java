package io.github.longshou.mcyukkuri.body;

/** Server-side value snapshot with separate health rules for each named use. */
public record BodyCondition(int wound, int burns, int mold, int filling,
                            boolean weak, boolean dying, boolean sick, boolean footBurned) {
    // D2: burns block breeding and individual play, just as skin wounds do.
    public boolean readyForReproduction() { return wound == 0 && burns == 0; }
    public boolean readyForDelivery() { return wound == 0 && burns == 0; }
    public boolean readyForPlay() { return wound == 0 && burns == 0; }
    public boolean readyForAffection() { return wound == 0 && burns == 0; }
    public boolean readyForGroupPlay() { return wound == 0 && burns == 0; }
    /** Real resource contests and defending close kin still happen through a minor level-1 scratch. */
    public boolean readyForContest() { return !dying && painSeverity() <= 1; }
    public boolean readyForWildEvent() { return wound == 0 && burns == 0; }
    public boolean readyForHouseCare() { return wound == 0 && burns == 0; }
    public boolean readyForAgitation() { return wound == 0; }
    public boolean readyForFactory() { return wound == 0 && mold == 0; }
    public boolean readyToLick() { return wound == 0 && burns == 0; }
    public boolean hasSkinOrBurnDamage() { return wound > 0 || burns > 0; }
    public boolean needsPainExpression() { return wound > 0 || burns > 0; }
    public boolean needsExtraRation() { return wound > 0; }
    public boolean blocksBreedingApproach() { return wound > 0 || burns > 0; }
    public boolean hasSicknessPressure() { return mold > 0; }
    public int painSeverity() { return painSeverity(wound, burns); }
    static int painSeverity(int wound, int burns) { return Math.max(wound, burns); }
}
