package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationArbiter;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;

/** Reads one body into {@link RumpDance}'s numbers and flags: the single place the dance looks at an entity. */
public final class RumpDancer {
    private RumpDancer() {}

    /** All three hair parts gone. */
    private static final int BALD = 7;
    /** A body this dirty or below this energy or fullness does not feel like it. */
    private static final int FILTHY = 40, TIRED_ENERGY = 25, HUNGRY = 30;

    /** The face the dance paints on the whole clip (the ground and the hat-boat rows paint the same one): read from its row, no literal. */
    private static String danceFace() { return Moments.face(Moments.select("behaviors", Behaviors.RUMP_DANCE, ""), 0, ""); }

    public static double eagerness(YukkuriEntity e) {
        var p = e.life().personality();
        return RumpDance.eagerness(p.friendliness(), p.selfControl(), p.boldness());
    }

    /** Whether the face it dances with would be let through now. */
    static boolean faceFree(YukkuriEntity e) { return e.canShowFace(danceFace()); }

    public static RumpDance.Facts facts(YukkuriEntity e) { return facts(e, false); }

    public static RumpDance.Facts facts(YukkuriEntity e, boolean ignoreFace) {
        var life = e.life();
        var condition = e.body().condition();
        return new RumpDance.Facts(!life.hasAccessory() && !life.accessoryCustodied(), (e.body().hairLoss() & BALD) == BALD,
                condition.hasSkinOrBurnDamage(), e.body().weak() || e.body().dying() || BodyAbility.frail(e), e.body().footBurned(),
                e.mind().feeling().subdued(), !ignoreFace && !faceFree(e) || PresentationArbiter.comfortBlocked(e), condition.mold() > 0 || life.hygiene() < FILTHY,
                !life.mouth().isEmpty() || !e.component(YukkuriComponents.MOUTH).freeForExternalWork(),
                !e.getPassengers().isEmpty() || e.family().carryingOrLifting(), !e.childhood().canExercise(),
                life.energy() < TIRED_ENERGY || life.nutrition() < HUNGRY);
    }

    /** Whether this body is eager enough and free of every setting fact to dance now. */
    public static boolean may(YukkuriEntity e) { return RumpDance.may(eagerness(e), facts(e)); }

    /** Same as {@link #may(YukkuriEntity)}, ignoring the current reaction face when an owner invite preempts playful sumo. */
    public static boolean may(YukkuriEntity e, boolean preemptsPlayfulSumo) {
        return RumpDance.may(eagerness(e), facts(e, preemptsPlayfulSumo));
    }

    /** Whether the dance's smile would show from its first tick (a dance with no turn before it opens straight on it). */
    public static boolean smileReady(YukkuriEntity e) { return e.faceReady(danceFace()); }

    /** A shy one (timid and attached) dances only before someone it trusts. */
    public static boolean shy(YukkuriEntity e) { return e.life().personality().temperament().is(Gate.SHY_REFUSAL); }

    /** The body that is hurt or weak keeps the shown rump as an inspection it cries through; any other shows it with a flush. */
    public static boolean hurting(YukkuriEntity e) {
        var facts = facts(e);
        return facts.hurt() || facts.weakOrFrail() || facts.footBurned();
    }
}
