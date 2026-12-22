package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;

record CannibalDrive(double score, double threshold) {
    /** Below this a kin who saw a body being eaten only looks on (the witness reaction); at or above it guards the body. */
    static final double GUARD_WILL = 55;
    /** Fear of a perceived guard takes this much of the carrion score per point. */
    static final double GUARD_FEAR_WEIGHT = .25;
    /** Stench above the eater's own shared tolerance (RemainsRot) takes this much of the carrion score per excess unit. */
    static final double STENCH_WEIGHT = 3.0;
    /** Ticks of close-range sniffing and cringing at the body before the eater lowers its mouth and emits {@code Cue.CARRION_ATTEMPT}. */
    static final int PROBE_CUE_DELAY = 15;

    static CannibalDrive hunt(float nutrition, Temperament traits, int fear, double powerDifference, int scorn) {
        double score = 55 + (12 - nutrition) * 3 + traits.boldness() * .25
                - traits.friendliness() * .45 - traits.selfControl() * .2 - fear * .5 + powerDifference;
        return new CannibalDrive(score, Math.max(45, scorn));
    }

    /**
     * Eating a body of its own kind (fresh = 0, stale = 1; rotten is never considered). Only below nutrition 4 does it come up,
     * and then only a body whose friendliness and self-control are both clearly low brings itself to it: at 50/50 even full
     * starvation stays under the threshold. Relatives and bodies it was fond of are harder still, and so is the fear of a
     * guard it perceives beside the body ({@code guardFear}) or stench above its shared tolerance ({@code stenchExcess}).
     */
    static CannibalDrive carrion(float nutrition, int stage, int friendliness, int selfControl, boolean related, int affection, int guardFear) {
        return carrion(nutrition, stage, friendliness, selfControl, related, affection, guardFear, 0);
    }

    static CannibalDrive carrion(float nutrition, int stage, int friendliness, int selfControl, boolean related, int affection, int guardFear,
                                 double stenchExcess) {
        double score = 39 + 4 * (4 - nutrition) - friendliness * .35 - selfControl * .3 - 10 * stage
                - (related ? 20 : 0) - Math.max(0, affection) * .2
                - guardFear * GUARD_FEAR_WEIGHT - Math.max(0, stenchExcess) * STENCH_WEIGHT;
        return new CannibalDrive(score, 35);
    }

    /** Approach speed through corpse stench: normal pace when within tolerance, slowing to 0.95..0.62 as stench desire grows. */
    static double approachSpeed(double stenchDesire) {
        return stenchDesire <= 0 ? 1.0 : .95 - .33 * Math.clamp(stenchDesire, 0, 1);
    }

    /** Stench excess that first makes an approaching eater halt and cringe: 0.22 for impulsive bodies up to 0.38 for stoic ones. */
    static double flinchExcess(int selfControl) {
        return .22 + .16 * Temperament.ramp(selfControl, 20, 85);
    }

    /** Duration of the mid-approach stench cringe pause (18..32 ticks): longer in worse stench or with lower self-control. */
    static int flinchTicks(double stenchDesire, int selfControl) {
        double share = Math.clamp(Math.clamp(stenchDesire, 0, 1) * .75 + (1 - Temperament.ramp(selfControl, 20, 85)) * .25, 0, 1);
        return (int) Math.round(18 + 14 * share);
    }

    /** Total close-range sniff-and-probe hold before the first bite (35..55 ticks): longer in stronger stench or with higher self-control. */
    static int probeTicks(double stenchDesire, int selfControl) {
        double share = Math.clamp(Math.clamp(stenchDesire, 0, 1) * .6 + Temperament.ramp(selfControl, 10, 80) * .4, 0, 1);
        return (int) Math.round(35 + 20 * share);
    }

    /** Cooldown after stench forces a carrion eater back (300..800 ticks): stronger stench keeps it away longer. */
    static int stenchBackoff(double stenchDesire) {
        return (int) Math.round(300 + 500 * Math.clamp(stenchDesire, 0, 1));
    }

    /** After a stench retreat, retrying the same body requires changed conditions: hunger rose (nutrition fell by 0.5+) or felt peak stench eased (0.15+). */
    static boolean stenchRetryAllowed(float previousNutrition, float currentNutrition, double previousPeakExcess, double currentPeakExcess) {
        return currentNutrition <= previousNutrition - .5f || currentPeakExcess <= previousPeakExcess - .15;
    }

    /**
     * Whether the eater emits {@code Cue.CARRION_ATTEMPT}: never for an offered body, never while still walking up,
     * only once it lowers its mouth during close-range probe ({@code probeElapsed >= PROBE_CUE_DELAY}) or on a bite.
     */
    static boolean emitsAttemptCue(boolean offeredBody, boolean arrived, int probeElapsed, boolean biting) {
        return !offeredBody && arrived && (biting || probeElapsed >= PROBE_CUE_DELAY);
    }

    /**
     * Sole gate for a kin to evaluate guarding/witnessing: requires a received {@code Cue.CARRION_ATTEMPT} and actual sight of
     * the kin remains within guard range (hearing alone never bypasses seeing the body).
     */
    static boolean guardTrigger(boolean cueReceived, boolean seesRemains, boolean related, boolean eligible, boolean inRange) {
        return cueReceived && seesRemains && related && eligible && inRange;
    }

    /**
     * Guard perception at its persistence limit: the eater is still at the body only if the guard sees it within the intrusion
     * radius and not fleeing — never by reading the eater's private mode.
     */
    static boolean guardSeesEaterAtBody(boolean seesEater, boolean eaterFleeing, double eaterToBodySq, double intrusionSq) {
        return seesEater && !eaterFleeing && eaterToBodySq <= intrusionSq;
    }

    /** What the tie to the dead adds to the will to guard its body: mate 28, own young 30, other kin 18; grieving adds 12, 10, 8, scaled by {@code closeness} (0-1). */
    static double bondBonus(boolean mate, boolean child, boolean mourning, float closeness) {
        double base = mate ? (mourning ? 40 : 28) : child ? (mourning ? 40 : 30) : (mourning ? 26 : 18);
        return base * Math.clamp(closeness, 0f, 1f);
    }

    /** Maximum fear penalty when the corpse eater is a dangerous creature (predator yukkuri or non-yukkuri mob); scales down with boldness. */
    static final double DANGEROUS_EATER_FEAR = 25;

    /** The will to guard a kin body against the one eating it (starvation of its own weighs against it); {@link #willing} means guard, otherwise it only witnesses. */
    static CannibalDrive guard(double bondBonus, int friendliness, int attachment, int boldness, int selfControl, int affinity, float nutrition) {
        return guard(bondBonus, friendliness, attachment, boldness, selfControl, affinity, nutrition, false, 0);
    }

    /** As {@link #guard}, weighting fear of a dangerous eater (predator yukkuri or non-yukkuri mob) against the will to stand ground. */
    static CannibalDrive guard(double bondBonus, int friendliness, int attachment, int boldness, int selfControl, int affinity,
                               float nutrition, boolean dangerousEater, int fearOfEater) {
        double dangerPenalty = dangerousEater
                ? DANGEROUS_EATER_FEAR * (1 - Temperament.ramp(boldness, 20, 85)) + .25 * Math.max(0, fearOfEater)
                : 0;
        double will = bondBonus + .45 * friendliness + .15 * attachment + .15 * boldness + .10 * selfControl
                + .25 * Math.max(0, affinity) - .8 * Math.max(0, 12 - nutrition) - dangerPenalty;
        return new CannibalDrive(will, GUARD_WILL);
    }

    /**
     * Whether a willing corpse guard rushes and strikes the eater rather than protesting beside the body.
     * Against a dangerous eater (predator or non-yukkuri creature), only a very bold, combat-fit body risks melee contact.
     */
    static boolean guardAttacks(int boldness, int fear, double powerDifference, boolean dangerousEater, boolean combatFit) {
        double threshold = dangerousEater ? 75 : 50;
        return combatFit && boldness - fear * .5 + powerDifference >= threshold;
    }

    /**
     * Whether a body may start or continue a corpse guard given its current flight and damage state.
     * Pure sight-panic caused solely by the dangerous corpse eater itself does not hard-veto guarding,
     * whereas being pinned, low health against a dangerous eater, any recent physical blow before starting
     * (or from a third-party attacker during guard), or fleeing another threat always preserves flight.
     */
    static boolean guardFlightAllows(boolean dangerous, boolean panicking, boolean pinned, float healthRatio,
                                     float fleeHealth, boolean struckByEater, boolean struckByOther,
                                     boolean fleeingOther, boolean boldRunningGuard) {
        if (pinned) return false;
        if (dangerous && healthRatio <= fleeHealth) return false;
        if (struckByOther || fleeingOther) return false;
        if (dangerous && !boldRunningGuard && struckByEater) return false;
        if (!panicking) return true;
        return dangerous && (boldRunningGuard || !struckByEater);
    }

    /** How long a timid guard keeps protesting before it gives up: 480 ticks, up to 720 for a devoted, self-controlled one (shorter than the 900 of the whole guard). */
    static int persistence(int attachment, int selfControl) {
        return (int) Math.round(480 + 240 * Temperament.ramp(attachment + selfControl, 60, 180));
    }

    /** Ticks a driven-off eater does not look for a meal again: 120, up to 480 as its fear of the one that drove it rises to 60. */
    static int hesitation(int fear) {
        return (int) Math.round(120 + 360 * Temperament.ramp(fear, 0, 60));
    }

    /** Below this score a child cannot bring itself to eat the body its parent gave it (it weeps beside it instead). */
    static final double ACCEPT_AT = 50;

    /** How badly it needs the meal: half from the missing nutrition (full at 0, none from 2 up), half from the health lost (full at 0, none from half up). */
    static double needUrgency(float nutrition, float healthRatio) {
        return .5 * Temperament.ramp(2 - nutrition, 0, 2) + .5 * Temperament.ramp(.5 - healthRatio, 0, .5);
    }

    /** The instinct to live: nothing above 35% health, 45 at 10% or less, so nobody starves beside the gift it was given. */
    static double instinctFloor(float healthRatio) {
        return 45 * Temperament.ramp(.35 - healthRatio, 0, .25);
    }

    /**
     * Whether a child can eat the body its parent offered: the need and the instinct for life for it, a composed (patient) or selfish
     * nature for it, clinging attachment and timidity against it, and little fondness for the giver lets it eat more easily.
     * {@code affinity} is the closeness to the dead (0-100).
     */
    static double acceptScore(double needUrgency, double instinctFloor, double patient, double selfish, double attached, double timid, int affinity) {
        return 45 + 30 * needUrgency + instinctFloor + 20 * patient + 20 * selfish - 35 * attached - 15 * timid
                + 10 * (1 - Math.clamp(affinity, 0, 100) / 100.0);
    }

    /** Ticks before the first bite of an accepted gift: 5 for the one that bites at once, up to 40 for the one that pauses tearfully. */
    static int biteHesitation(double acceptScore) {
        return (int) Math.round(Math.clamp(70 - acceptScore, 5, 40));
    }

    /** Ticks a refusing child stays weeping beside the body before it weighs the meal again: 140, up to 240 for the clinging one that is not yet desperate. */
    static int refuseHold(double attached, double needUrgency) {
        return (int) Math.round(140 + 100 * attached * (1 - needUrgency));
    }

    /** Continuous ASK duration (60–97 ticks inside Gate.SELF_OFFER): timider parents hold longer before insisting. */
    static int offerAskTicks(Temperament t) {
        return 60 + (int) Math.round(50.0 * t.timid());
    }

    /** Continuous borderline waver probability rolled once mid-INSIST (~0.23 at gate edge, ~0.08 at boldness 60, 0 at boldness >= 80). */
    static double offerWaverChance(Temperament t) {
        return 0.5 * t.timid() * (1.0 - 0.5 * t.caring());
    }

    /** Composure bands for self-offering faces (overlapping ramps on child attachment/affinity, self-control, and boldness). */
    static final double OFFER_GIVE_SMILE = 0.45, OFFER_ASK_SMILE = 0.65, OFFER_INSIST_HOLD_SMILE = 0.78;

    /**
     * Offering parent's calm, loving resolve in [0, 1] from three overlapping ramps:
     * child attachment & fondness ({@code attachment} 35..90 and {@code affinity} 20..95, weight 0.35),
     * self-control ({@code selfControl} 25..85, weight 0.35), and boldness ({@code boldness} 35..85, weight 0.30).
     */
    static double offerComposure(Temperament t, int affinity) {
        double bond = 0.5 * Temperament.ramp(t.attachment(), 35, 90) + 0.5 * Temperament.ramp(affinity, 20, 95);
        double calm = Temperament.ramp(t.selfControl(), 25, 85);
        double resolve = Temperament.ramp(t.boldness(), 35, 85);
        return 0.35 * bond + 0.35 * calm + 0.30 * resolve;
    }

    /** ASK face: calm, loving, resolved parents reassure with {@code teary_smile}; anxious/timid ones plead with {@code teary}. */
    static String offerAskFace(double composure) {
        return StateOverrides.activity("offer.ask", composure >= OFFER_ASK_SMILE ? "resolved" : "");
    }

    /** First half of INSIST: mirrors ASK composure before the child's refusal tests the parent's resolve. */
    static String offerInsistStartFace(double composure) {
        return StateOverrides.activity("offer.insist_start", composure >= OFFER_ASK_SMILE ? "resolved" : "");
    }

    /** Second half of INSIST (tick 32+): deeply resolved holds {@code teary_smile}; mid-composed softens to {@code teary}; timid/desperate cries. */
    static String offerInsistMidFace(double composure) {
        return StateOverrides.activity("offer.insist_mid",
                composure >= OFFER_INSIST_HOLD_SMILE ? "resolved" : composure >= OFFER_ASK_SMILE ? "steady" : "");
    }

    /** GIVE pre-crack face (0..1.5 s): composed/loving parents offer a final {@code teary_smile}; desperate/timid ones keep crying ({@code cry}). */
    static String offerGiveFace(double composure) {
        return StateOverrides.activity("offer.give", composure >= OFFER_GIVE_SMILE ? "resolved" : "");
    }

    /** Moment row for GIVE ({@code behavior_self_offer_give} or {@code behavior_self_offer_give_cry}). */
    static String offerGiveMoment(double composure) {
        return composure >= OFFER_GIVE_SMILE ? "behavior_self_offer_give" : "behavior_self_offer_give_cry";
    }

    boolean willing() { return score >= threshold; }

    // ---- the willingness table: how strongly each willing drive wants in the body's one chooser (0-100, the same scale as every other want)

    /** A willing hunt, carrion meal or guard starts at this and gains its margin over its own threshold. */
    static final double WILL_BASE = 50;
    /** A gift of its parent's body that it may eat, for a child beside it (an urgent response). */
    static final double OFFERED_STRENGTH = 90;
    /** A kin that could not bring itself to guard only stares at the eater: above the small reactions to the eater itself (a snub at its
     *  dirt, about 50), below a pressing need. */
    static final double WITNESS_STRENGTH = 55;

    /** The want of a willing drive: {@link #WILL_BASE} plus how far its score clears its threshold, within 50-100; 0 when it is not willing. */
    double strength() { return willing() ? Math.clamp(WILL_BASE + (score - threshold), WILL_BASE, 100) : 0; }

    /**
     * What a refusal of the gift is read against: the offerer's own hunger (in threes) and the child's need (nutrition in halves, health in tenths).
     * An unchanged fact is one decision; a real change on either side is a new one.
     */
    static java.util.List<Integer> offerFact(float ownNutrition, float childNutrition, float childHealth) {
        return java.util.List.of((int) Math.floor(ownNutrition / 3), (int) Math.floor(childNutrition * 2), (int) Math.floor(childHealth * 10));
    }

    /** Leaving a smell it bears badly: 40, up to 90 as the stench passes what it tolerates by more (desire 0-1). */
    static double avoidStrength(double stenchDesire) { return 40 + 50 * Math.clamp(stenchDesire, 0, 1); }
}
