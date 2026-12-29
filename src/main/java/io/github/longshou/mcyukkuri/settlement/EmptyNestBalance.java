package io.github.longshou.mcyukkuri.settlement;

/**
 * Pure weighing helpers for unboarded empty dens, sealing before departure, scoundrel eviction risk,
 * and ownership transfer conservation. Zero Minecraft imports so unit tests stay deterministic.
 */
public final class EmptyNestBalance {
    /** How long a losing household avoids retaking the den it lost (1 game day). */
    public static final long EVICTED_AVOID_TICKS = 24000L;
    /** How long a seeker skips a den it doubted, saw sealed, or could not enter (2 minutes). */
    public static final long SKIP_AVOID_TICKS = 2400L;
    /** How long a seeker remembers a den it actually found lived-in (adults or babies inside; 1 game day). */
    public static final long LIVED_IN_AVOID_TICKS = 24000L;
    /** Repeated failed eviction risk checks lengthen the pause. */
    public static final long RISK_REPEAT_AVOID_TICKS = 3600L;
    /** How long a body's own den loss strongly boosts sealing before leaving (5 game days). */
    public static final long OWN_LOSS_MEMORY_TICKS = 5L * 24000L;
    /** How long witnessing or hearing a neighbour lose a den boosts sealing before leaving (3 game days). */
    public static final long NEIGHBOR_LOSS_MEMORY_TICKS = 3L * 24000L;
    /** Scoundrel score threshold for taking a nest with babies inside or evicting occupants at home. */
    public static final double SCOUNDREL_THRESHOLD = 0.40;

    public enum InspectAction { ENTER, WAIT, SKIP }

    public record InspectInputs(
            boolean hasBabies,
            boolean hasFood,
            boolean warmBed,
            boolean hasTreasures,
            boolean crowded,
            boolean homeLost,
            boolean shelterUrgent,
            boolean couple,
            float nutrition,
            int friendliness,
            int selfControl,
            int boldness,
            boolean alreadyWaited
    ) {}

    public record SealInputs(
            double ruleProbability,
            int selfControl,
            int intelligence,
            double ownLossMemory,
            double neighborLossMemory,
            boolean hurried,
            float nutrition,
            double childFoodUrgency,
            boolean rainOrDusk
    ) {}

    private EmptyNestBalance() {}

    /**
     * Continuous scoundrel score (0..1) from personality axes only (never species):
     * harsh (low friendliness), unrestrained (low self-control), and bold enough to push others around.
     */
    public static double scoundrelScore(int friendliness, int selfControl, int boldness) {
        double mean = Math.clamp((60.0 - Math.clamp(friendliness, 0, 100)) / 45.0, 0.0, 1.0);
        double imp = Math.clamp((60.0 - Math.clamp(selfControl, 0, 100)) / 45.0, 0.0, 1.0);
        double bold = Math.clamp((Math.clamp(boldness, 0, 100) - 20.0) / 60.0, 0.0, 1.0);
        return mean * (0.4 + 0.4 * imp) * (0.4 + 0.6 * bold);
    }

    public static boolean isScoundrel(int friendliness, int selfControl, int boldness) {
        return scoundrelScore(friendliness, selfControl, boldness) >= SCOUNDREL_THRESHOLD;
    }

    /** Linearly decaying memory weight in [0, 1] over {@code windowTicks}. */
    public static double memoryWeight(long elapsedTicks, long windowTicks) {
        if (windowTicks <= 0L || elapsedTicks >= windowTicks) return 0.0;
        if (elapsedTicks <= 0L) return 1.0;
        return 1.0 - elapsedTicks / (double) windowTicks;
    }

    /**
     * How a homeseeker responds after sniffing and looking around an unboarded den with no adult seen inside.
     * Babies inside turn away everyone except a scoundrel. Visible stores, warm bedding, and treasures make
     * the kind and timid doubt: they wait briefly and then leave it alone unless urgency outweighs doubt.
     */
    public static InspectAction inspectDen(InspectInputs in) {
        double scoundrel = scoundrelScore(in.friendliness(), in.selfControl(), in.boldness());
        if (in.hasBabies() && scoundrel < SCOUNDREL_THRESHOLD) return InspectAction.SKIP;
        double trace = Math.min(1.0,
                (in.hasFood() ? 0.35 : 0.0)
                + (in.warmBed() ? 0.30 : 0.0)
                + (in.hasTreasures() ? 0.35 : 0.0));
        if (trace <= 0.0) return InspectAction.ENTER;
        double kindness = Math.clamp(in.friendliness(), 0, 100) / 100.0;
        double timidity = 1.0 - Math.clamp(in.boldness(), 0, 100) / 100.0;
        double patience = Math.clamp(in.selfControl(), 0, 100) / 100.0;
        double hungerUrgency = Math.clamp((50.0 - in.nutrition()) / 50.0, 0.0, 1.0) * 0.20;
        double urgency = Math.clamp(
                (in.crowded() ? 0.25 : 0.0)
                + (in.homeLost() ? 0.30 : 0.0)
                + (in.shelterUrgent() ? 0.25 : 0.0)
                + (in.couple() ? 0.10 : 0.0)
                + hungerUrgency, 0.0, 0.70);
        double doubt = trace * (0.55 * kindness + 0.45 * timidity + 0.15 * patience - 0.55 * scoundrel)
                - 0.45 * urgency;
        if (doubt >= 0.35) {
            return (!in.alreadyWaited() && (patience >= 0.45 || timidity >= 0.50))
                    ? InspectAction.WAIT : InspectAction.SKIP;
        }
        if (doubt >= 0.16) {
            if (!in.alreadyWaited()) return InspectAction.WAIT;
            return (kindness >= 0.60 && scoundrel < 0.20 && urgency < 0.35)
                    ? InspectAction.SKIP : InspectAction.ENTER;
        }
        return InspectAction.ENTER;
    }

    /** Wait duration outside/at the mouth when doubting traces (120..320 ticks). */
    public static int inspectWaitTicks(int selfControl, int boldness) {
        double patience = Math.clamp(selfControl, 0, 100) / 100.0;
        double timidity = 1.0 - Math.clamp(boldness, 0, 100) / 100.0;
        return 120 + (int) Math.round(140.0 * patience + 60.0 * timidity);
    }

    /**
     * Probability that a skilled owner seals the den mouth before departing (or during an outing).
     * Raised by own loss and neighbor losses; lowered when hurried or simple-minded.
     */
    public static double sealBeforeLeaveChance(SealInputs in) {
        return sealBeforeLeaveChance(in, false, false);
    }

    /** Adds cold-weather urgency to sealing before leaving (young-bearing dens close first). */
    public static double sealBeforeLeaveChance(SealInputs in, boolean cold, boolean hasYoung) {
        double sc = Math.clamp(in.selfControl(), 0, 100);
        double base = Math.clamp(in.ruleProbability(), 0.0, 1.0) * (0.15 + 0.007 * sc);
        double boost = 0.40 * Math.clamp(in.ownLossMemory(), 0.0, 1.0)
                + 0.25 * Math.clamp(in.neighborLossMemory(), 0.0, 1.0)
                + (cold ? (hasYoung ? 0.35 : 0.20) : 0.0);
        double hungerHurry = in.nutrition() < 45f ? Math.clamp((45.0 - in.nutrition()) / 30.0, 0.0, 1.0) * 0.45 : 0.0;
        double lowCtrlHurry = sc < 35.0 ? (35.0 - sc) / 35.0 * 0.25 : 0.0;
        double hurry = Math.min(1.0,
                (in.hurried() ? 0.35 : 0.0)
                + hungerHurry
                + Math.clamp(in.childFoodUrgency(), 0.0, 1.0) * 0.40
                + (!cold && in.rainOrDusk() ? 0.25 : 0.0)
                + lowCtrlHurry);
        double raw = Math.clamp(base + boost - 0.35 * hurry, 0.0, 0.95);
        if (Math.clamp(in.intelligence(), 0, 100) <= 30) raw *= 0.30;
        return raw;
    }

    /** Shared raid/eviction nerve based on timidity and hunger (matches DenRaid's exact formula). */
    public static double raidNerve(double timid, float nutrition, float hungryThreshold) {
        double hungerRamp = Math.clamp((nutrition - 15.0) / Math.max(1.0, hungryThreshold - 15.0), 0.0, 1.0);
        return 1.0 - Math.clamp(timid, 0.0, 1.0) * hungerRamp;
    }

    /** Nerve for a scoundrel attempting to evict residents who are home. */
    public static double evictNerve(int boldness, double scoundrel, float healthRatio, boolean homeUrgent) {
        double bold = Math.clamp(boldness, 0, 100) / 100.0;
        double health = Math.clamp(healthRatio, 0.1f, 1.0f);
        double raw = bold * (0.65 + 0.35 * Math.clamp(scoundrel, 0.0, 1.0)) * health + (homeUrgent ? 0.10 : 0.0);
        return Math.clamp(raw, 0.05, 0.95);
    }

    /** Shared perceived-numbers risk check (used by both DenRaid and scoundrel eviction). */
    public static boolean raidTooRisky(int allies, int guards, int cap, double nerve) {
        double clampedNerve = Math.clamp(nerve, 0.0, 1.0);
        int cappedGuards = Math.max(0, Math.min(guards, cap));
        int cappedAllies = Math.max(1, Math.min(allies, cap));
        return cappedGuards * (1.0 - clampedNerve) > cappedAllies * clampedNerve;
    }

    /**
     * How many real food portions the loser packs when leaving a lost den.
     * Babies come first: a mouth reserved to carry a child packs nothing, leaving the entire store to the winner.
     */
    public static int packAmount(int pileFood, int mouthCap, int fetchMax, boolean mouthReservedForYoung) {
        if (mouthReservedForYoung || pileFood <= 0 || mouthCap <= 0 || fetchMax <= 0) return 0;
        return Math.min(pileFood, Math.min(mouthCap, fetchMax));
    }

    /** Whether a displaced owner/partner perceives a takeover right at the den (never from afar or merely outside an empty unsealed burrow). */
    public static boolean perceivesTakeoverAtDen(boolean seesScreen, boolean perceivesOccupants, boolean insideWithStrangers) {
        return seesScreen || perceivesOccupants || insideWithStrangers;
    }

    /** Whether a kin member actually witnessed/endured an eviction and should react instead of keeping its address until return. */
    public static boolean evictionAffectsMember(boolean isLoser, boolean insideDen, boolean seesLoser,
                                                boolean seesWinner, boolean heardAlarm, boolean carriedByWitness) {
        return isLoser || insideDen || seesLoser || seesWinner || heardAlarm || carriedByWitness;
    }

    /** Non-scoundrels pick a vacant burrow or enclosed cave to dig/claim over inspecting an occupied-looking neighbour. */
    public static boolean preferOwnSiteOverInspect(boolean isScoundrel, boolean hasVacantChoice) {
        return hasVacantChoice && !isScoundrel;
    }

    /** Avoidance memory duration after an inspection refusal; lived-in dens are remembered for a full game day. */
    public static long inspectAvoidTicks(String reason) {
        return switch (reason) {
            case "occupied", "babies" -> LIVED_IN_AVOID_TICKS;
            case "risk" -> RISK_REPEAT_AVOID_TICKS;
            default -> SKIP_AVOID_TICKS;
        };
    }

    /** Whether a previous resident keeps its existing bed slot when the nest changes hands to {@code winner}. */
    public static boolean keepResidentOnTakeOver(boolean isWinner, boolean relatedToWinner,
                                                 boolean knownDead, boolean validSlot) {
        return !isWinner && relatedToWinner && !knownDead && validSlot;
    }

    /** Whether a displaced member perceiving no intruder and only its own kin/mates in an unsealed den may settle again. */
    public static boolean reclaimOwnFamilyDen(boolean perceivesOwnKinOrMouth, boolean sealed,
                                              boolean hasResidents, boolean perceivesIntruder,
                                              boolean allResidentsRelated) {
        return perceivesOwnKinOrMouth && !sealed && hasResidents && !perceivesIntruder && allResidentsRelated;
    }

    /** Whether an absent adult kin/mate still addressed at {@code oldDen} should delay eviction migration (even with no group). */
    public static boolean isUnawareKinAtOldDen(boolean inAwareList, boolean aliveAdultWildFree,
                                               boolean sameOrNoGroup, boolean isKinOrMate,
                                               boolean atOldDen) {
        return !inAwareList && aliveAdultWildFree && sameOrNoGroup && isKinOrMate && atOldDen;
    }

    /** Re-evaluated from persisted eviction loss memory and group state (no saved pending bridge flag). */
    public static boolean shouldRetryEvictionMigration(boolean adultWildHomeless, boolean simpleGroupNotMoving,
                                                       boolean calmAndAwake, boolean retryDue,
                                                       long lastDenLossAt, long settledAt, long now) {
        return adultWildHomeless && simpleGroupNotMoving && calmAndAwake && retryDue
                && lastDenLossAt > 0L && lastDenLossAt >= settledAt && now - lastDenLossAt < EVICTED_AVOID_TICKS;
    }

    /** Whether a loser pleads / cries a tearful farewell rather than stamping or shrugging. */
    public static boolean pleadsOnLoss(int boldness, int attachment, int friendliness) {
        double b = Math.clamp(boldness, 0, 100) / 100.0;
        double a = Math.clamp(attachment, 0, 100) / 100.0;
        double f = Math.clamp(friendliness, 0, 100) / 100.0;
        return 0.45 * (1.0 - b) + 0.35 * a + 0.20 * f >= 0.55;
    }
}
