package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * Pure weights for a single grown adult's wish to pair when meeting a suitable other (user 12-28):
 * feeds directly into the existing courtship, greeting and stay-nearby choices rather than creating a second courting path.
 * No Minecraft imports.
 */
public final class PairingWish {
    /** How far a single adult sees a suitable, already-liked other to walk up and court (blocks). */
    public static final double COURT_SIGHT = 10.0;
    /** How far a single adult greets a suitable other so liking can grow (blocks; inside YukkuriSocial's 10-block peer keep). */
    public static final double GREET_SIGHT = 9.5;
    /** How far a single adult notices a suitable other to stay about nearby (blocks). */
    public static final double STAY_NEAR_RANGE = 16.0;
    /** Existing courtship desire for already-paired adults (unchanged). */
    public static final double BASE_COURT_DESIRE = 45.0;
    /** Refusal pause bounds in loaded ticks: 2 to 4 game days, shifted by character. */
    public static final long REFUSAL_MIN_TICKS = 48_000L, REFUSAL_MAX_TICKS = 96_000L;
    /** Distaste level at which a clean or picky adult turns down a filthy courtship partner. */
    public static final double DIRT_REFUSE_FLOOR = 0.45;
    /** Hygiene below which a single adult seeking a mate considers itself dirty enough to wash first. */
    public static final float WASH_FIRST_HYGIENE = 60.0f;

    /** Two-sided inputs for how much {@code own} minds {@code peer}'s dirt/smell when considering courtship. */
    public record DirtInputs(float ownHygiene, int ownDirt, float peerHygiene, int peerDirt,
                             boolean houseBody, boolean pet, long singleTicks, boolean inHeat,
                             float pentUp, Temperament temperament, int affinity) {}

    private PairingWish() {}

    private static double lean(Temperament t, float pentUp) {
        double friendly = Temperament.ramp(t.friendliness(), 20, 80);
        double bold = 1 - t.timid();
        double drive = Math.clamp(pentUp / 100.0, 0.0, 1.0);
        return .30 * t.attached() + .25 * friendly + .15 * bold + .30 * drive;
    }

    /**
     * Weight in FamilyLife's existing courtship offer: rises to 54..67 for a single adult without dependent young;
     * for paired adults who are calm, fed, housed, in season, and not tending young, rises to 54 so ordinary 50-score
     * errands do not crowd out family renewal forever (crowding/shelter/hunger gates still bound population).
     */
    public static double courtDesire(boolean single, boolean hasDependentYoung, boolean inHeat, float pentUp, Temperament t, int affinity) {
        if (!single) return hasDependentYoung ? BASE_COURT_DESIRE : Math.min(58.0, 54.0 + (inHeat ? 4.0 : 0.0) * (0.5 + 0.5 * lean(t, pentUp)));
        if (hasDependentYoung) return Math.min(39.0, 30.0 + 9.0 * lean(t, pentUp) + (inHeat ? 2.0 : 0.0));
        double liking = Temperament.ramp(affinity, 12, 60);
        return Math.min(67.0, 54.0 + 7.0 * lean(t, pentUp) + 3.0 * liking + (inHeat ? 3.5 : 0.0));
    }

    /** Bonus on YukkuriSocial's existing greet offer so two single adults actually walk up and greet (muted when caring for young). */
    public static double greetBonus(boolean single, boolean hasDependentYoung, boolean inHeat, float pentUp, Temperament t) {
        if (!single) return 0.0;
        double bonus = Math.min(34.0, 18.0 + 12.0 * lean(t, pentUp) + (inHeat ? 4.0 : 0.0));
        return hasDependentYoung ? bonus * 0.35 : bonus;
    }

    /** Score on RoamingGoal's existing companion walk so a single adult stays about near a suitable other (0 while tending young). */
    public static double stayNearScore(boolean single, boolean hasDependentYoung, boolean inHeat, float pentUp, Temperament t, int affinity) {
        if (!single || hasDependentYoung) return 0.0;
        return 26.0 + 14.0 * lean(t, pentUp) + (inHeat ? 2.0 : 0.0) + 2.0 * Temperament.ramp(affinity, 0, 40);
    }

    /**
     * Continuous pairing focus in [0, 1] when a single grown adult sees a suitable other (0 when paired or tending young):
     * weighs down ordinary leisure, non-nuzzle leisure invites and friendly sumo so they do not outrank greeting or courting.
     */
    public static double focus(boolean single, boolean hasDependentYoung, boolean inHeat, float pentUp, Temperament t) {
        if (!single || hasDependentYoung) return 0.0;
        return Math.clamp(0.45 + 0.55 * lean(t, pentUp) + (inHeat ? 0.15 : 0.0), 0.0, 1.0);
    }

    /** Scales down an ordinary leisure, non-nuzzle join, or friendly sumo score while focused on pairing (never hard-zeroes). */
    public static double dampDistraction(double score, double focus) {
        if (score <= 0.0 || focus <= 0.0) return Math.max(0.0, score);
        return Math.max(0.0, score * (1.0 - 0.72 * Math.clamp(focus, 0.0, 1.0)));
    }

    /** Raises the boredom floor before a single adult focused on pairing drifts into solo leisure (smoothly 30 -> ~52, never a hard ban). */
    public static double leisureBoredomFloor(double baseFloor, double focus) {
        if (focus <= 0.0) return baseFloor;
        return baseFloor + 22.0 * Math.clamp(focus, 0.0, 1.0);
    }

    /** Lowers the affectionate-nuzzle threshold toward a suitable single peer while focused on pairing (cooldown=600 still paces sessions). */
    public static int nuzzleAffectionFloor(int baseThreshold, double focus) {
        if (focus <= 0.0) return baseThreshold;
        return Math.max(8, baseThreshold - (int) Math.round(14.0 * Math.clamp(focus, 0.0, 1.0)));
    }

    /** Pure split between free pairing and nest-gated conception (arranged, tryst, or both nest stands within 8 blocks). */
    public static boolean mayConceive(boolean arranged, boolean tryst, boolean bothHaveNest, double nestDistSqr) {
        return arranged || tryst || bothHaveNest && nestDistSqr <= 64.0;
    }

    /** Only a free pair that was not already partnered triggers newlyPaired when conception is skipped or refused. */
    public static boolean shouldPair(boolean conceived, boolean alreadyPartners, boolean hasOtherStandingPartner) {
        return !conceived && !alreadyPartners && !hasOtherStandingPartner;
    }

    /** How long a suitor leaves the same adult alone after a refusal (2–4 game days, longer when timid or patient). */
    public static long refusalPauseTicks(Temperament t) {
        double hold = .55 * t.timid() + .45 * t.patient();
        return Math.round(REFUSAL_MIN_TICKS + (REFUSAL_MAX_TICKS - REFUSAL_MIN_TICKS) * hold);
    }

    /** Brief sadness strength (for EmotionCourse.courtshipRefused) after being turned down. */
    public static float refusalSorrow(Temperament t) {
        return .26f + .22f * (float) (.6 * t.attached() + .4 * (1 - t.patient()));
    }

    /**
     * Continuous courtship distaste in [0, 1.2] weighing both sides: how much the peer smells (low hygiene and dirt marks),
     * how much this individual minds dirt (house/pet kind, self-control, pride, timidity, low friendliness, and its own
     * cleanliness), softened by loneliness over days single, heat, pent-up drive, and existing liking.
     */
    public static double hygieneDistaste(DirtInputs in) {
        double peerSmell = Math.clamp(Temperament.ramp(70.0 - in.peerHygiene(), 0.0, 60.0)
                + 0.10 * Math.clamp(in.peerDirt(), 0, 3), 0.0, 1.0);
        if (peerSmell <= 0.0) return 0.0;
        var t = in.temperament();
        double picky = 0.55 + (in.houseBody() ? 0.25 : 0.0) + (in.pet() ? 0.20 : 0.0)
                + 0.25 * (Temperament.ramp(t.selfControl(), 35, 90) + t.cocky()) * 0.5
                + 0.15 * t.timid()
                - 0.25 * Temperament.ramp(t.friendliness(), 45, 95);
        double ownGap = in.ownHygiene() >= 50.0
                ? 0.25 * Temperament.ramp(in.ownHygiene() - 50.0, 0.0, 40.0)
                : -0.45 * Temperament.ramp(50.0 - in.ownHygiene(), 0.0, 40.0);
        ownGap -= 0.15 * Temperament.ramp(in.ownDirt(), 0, 3);
        double sensitivity = Math.clamp(picky + ownGap, 0.05, 1.20);
        double daysSingle = Math.clamp(in.singleTicks() / 24_000.0, 0.0, 5.0);
        double relief = 0.07 * daysSingle + (in.inHeat() ? 0.12 : 0.0)
                + 0.16 * Math.clamp(in.pentUp() / 100.0, 0.0, 1.0)
                + 0.16 * Temperament.ramp(in.affinity(), 15, 60);
        return Math.max(0.0, sensitivity * peerSmell - relief);
    }

    /** True when courtship distaste is strong enough to turn down the partner with a visible face. */
    public static boolean refusesDirty(double distaste) {
        return distaste >= DIRT_REFUSE_FLOOR;
    }

    /** Gentle desirability deduction on courtship offers so cleaner partners are favored when choices exist. */
    public static double cleanPenalty(double distaste) {
        return 16.0 * Math.clamp(distaste, 0.0, 1.0);
    }

    /** Extra drive weight for washing/grooming first when a dirty adult wants to pair or was just refused for dirt. */
    public static double washFirstBoost(boolean wantsToPair, float ownHygiene, boolean recentlyRefusedDirty, boolean waterNear) {
        if (!recentlyRefusedDirty && (!wantsToPair || ownHygiene >= WASH_FIRST_HYGIENE)) return 0.0;
        double need = 14.0 + 10.0 * Temperament.ramp(WASH_FIRST_HYGIENE - ownHygiene, 0.0, 50.0);
        return need + (recentlyRefusedDirty ? 14.0 : 0.0) + (waterNear ? 8.0 : 0.0);
    }
}
