package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.status.ThreatReaction;

/**
 * The shared question "can this body take part in something of this kind now" and "does this partner still hold".
 *
 * <p>Comfort is not play: a frightened or grieving body may be comforted, nuzzled, cared for, or led, while it does not
 * itself begin to sing, dance, exercise, play sumo, or smile happily through someone else's performance.</p>
 */
public final class Participation {
    public enum Kind {
        /** Songs, dances, exercise, playful sumo, happy song/dance audience. */
        PLAY,
        /** Nuzzling, company, kindness, farewell, welcome/birth/offering attendance. */
        COMFORT,
        /** Tending a young by body: first toilet, swaddle, a feeding under way. Aboard a boat too, where the caregiver keeps its seat. */
        CARE,
        /** Real contests over a bed, food, play station, or den larder. */
        CONTEST,
        /** Real obligations: sanction, den seal, mold exile, common hunt, elopement, sacrifice, self-offering, badge arcs. */
        DUTY
    }

    /** Pure snapshot of a body's momentary fitness for participation (no Minecraft types; unit-tested directly). */
    public record State(
            boolean alive,
            boolean removed,
            boolean awake,
            boolean inert,
            boolean passenger,
            boolean aboard,
            boolean inWater,
            boolean onFire,
            boolean panicking,
            boolean commandPlaying,
            boolean operating,
            boolean dying,
            boolean sedated,
            boolean nonYukkuri,
            boolean weak,
            boolean pain,
            boolean severePain,
            boolean grieving,
            boolean subdued,
            boolean raging,
            boolean frightened,
            boolean partingGaze,
            boolean reserved,
            boolean urgentNeed,
            boolean carrying,
            boolean laboring,
            float nutrition,
            float energy,
            float toiletPressure,
            float wetness
    ) {
        public boolean physicalBase(boolean allowPassenger, boolean allowCommand, boolean allowDying) {
            return alive && !removed && awake && !inert
                    && (allowPassenger || !passenger)
                    && !inWater && !onFire && !panicking
                    && (allowCommand || !commandPlaying)
                    && !operating
                    && (allowDying || !dying)
                    && !sedated && !nonYukkuri;
        }
    }

    private Participation() {}

    /** Snapshot of a live body's momentary participation facts. */
    public static State snapshot(YukkuriEntity body) {
        var life = body.life();
        var cond = body.body().condition();
        var feeling = body.mind().feeling();
        boolean subdued = feeling.subdued();
        boolean raging = feeling.kind() == EmotionCourse.Kind.RAGE && subdued;
        return new State(
                body.isAlive(),
                body.isRemoved(),
                !life.isSleeping(),
                body.inert(),
                body.isPassenger(),
                body.getVehicle() instanceof SurfaceHost,
                body.isInWaterOrBubble(),
                body.isOnFire(),
                body.isPanicking(),
                body.isCommandPlaying(),
                body.operations().active(),
                cond.dying(),
                life.sedated(),
                body.mind().nonYukkuri(),
                cond.weak(),
                cond.needsPainExpression(),
                !cond.readyForContest(),
                body.grieving(),
                subdued,
                raging,
                frightened(body),
                feeling.prefersPartingGaze(),
                WildEvents.reserved(body),
                life.hasUrgentNeed(),
                body.family().carry().carrying(),
                body.family().laboring(),
                life.nutrition(),
                life.energy(),
                life.toiletPressure(),
                life.wetness()
        );
    }

    /** True while actively frightened (panicking, terror peak, active threat stage, holding a threat stance, or afraid of a person). */
    public static boolean frightened(YukkuriEntity body) {
        var threat = body.status().reactions().threat();
        return body.isPanicking() || body.mind().feeling().shaking() || threat.stage() != ThreatReaction.Stage.NONE || threat.holdingStance()
                || body.person().afraid()
                || "fear.human_watch".equals(body.reactionEntry()) && !body.reactionMoment().isEmpty();
    }

    /** True while feeling grief, terror (onset/peak/easing), rage (onset/peak), or an active threat reaction. */
    public static boolean distressed(YukkuriEntity body) {
        return body.mind().feeling().subdued() || frightened(body) || body.grieving();
    }

    /** True while a body is physically awake, safe, grounded/free of carriage and under its own control. */
    public static boolean physicallyPresent(YukkuriEntity body) {
        return snapshot(body).physicalBase(false, false, false);
    }

    /** True when two bodies stand on the ground or share the same {@link SurfaceHost} vehicle. */
    public static boolean sameHost(YukkuriEntity a, YukkuriEntity b) {
        return !a.isPassenger() && !b.isPassenger()
                || a.getVehicle() instanceof SurfaceHost && a.getVehicle() == b.getVehicle();
    }

    /** Whether a body can initiate or actively perform {@code kind} right now. */
    public static boolean can(YukkuriEntity body, Kind kind, boolean continuing) {
        return can(snapshot(body), kind, continuing);
    }

    /** Pure admission check for an initiator/actor of {@code kind}. */
    public static boolean can(State s, Kind kind, boolean continuing) {
        return switch (kind) {
            case PLAY -> s.physicalBase(false, false, false) && !s.reserved && !s.laboring
                    && !s.weak && !s.pain && !s.grieving && !s.subdued && !s.frightened && !s.partingGaze
                    && hasReserve(s, continuing);
            case COMFORT -> s.physicalBase(false, false, false) && !s.reserved && !s.laboring
                    && !s.weak && !s.pain && !s.grieving && !s.subdued && !s.frightened
                    && hasReserve(s, continuing);
            // A lean or tired parent still licks and wraps its young; what it gives away of its own food FamilyFeeding weighs itself.
            case CARE -> s.physicalBase(s.aboard, false, false) && !s.laboring
                    && (continuing ? careContinuationReserve(s) : !s.urgentNeed);
            case CONTEST -> s.physicalBase(false, false, false) && !s.reserved && !s.laboring && !s.severePain
                    && !s.grieving && !s.subdued && !s.frightened;
            case DUTY -> s.physicalBase(false, false, false) && !s.laboring && !s.carrying;
        };
    }

    /** Whether {@code partner} still holds as the other participant in {@code kind} with {@code actor}. */
    public static boolean partnerHolds(YukkuriEntity actor, YukkuriEntity partner, Kind kind, boolean continuing) {
        if (partner == null || partner == actor || partner.level() != actor.level()) return false;
        return allowsPartner(snapshot(partner), kind, continuing, sameHost(actor, partner));
    }

    /**
     * Pure check for the partner/receiver side of {@code kind}.
     *
     * <p>{@code COMFORT} allows frightened, grieving, weak, hurt, or needy bodies to be comforted, nuzzled, kept company,
     * or led, in the same boat too (only rage onset/peak and a scene that holds the body refuse comfort). {@code CARE} allows worried/sad receivers and checks dryness.
     * {@code PLAY} requires the same calm, healthy readiness as the initiator.</p>
     */
    public static boolean allowsPartner(State s, Kind kind, boolean continuing, boolean sameHost) {
        return switch (kind) {
            case PLAY -> can(s, Kind.PLAY, continuing);
            case COMFORT -> s.physicalBase(sameHost, false, false) && !s.reserved && !s.raging;
            case CARE -> s.physicalBase(sameHost, false, false) && s.wetness <= 40;
            case CONTEST -> can(s, Kind.CONTEST, continuing);
            // The one a duty is done to need not be at leisure: it may still be holding a pose or command.
            case DUTY -> s.physicalBase(false, true, false);
        };
    }

    /** Whether {@code body} holds enough reserve for a {@link Kind#CARE} continuation or newborn first meal. */
    public static boolean careContinuationReserve(State s) {
        return s.nutrition >= 15 && s.energy >= 15 && s.toiletPressure < 90 && s.wetness <= 40;
    }

    /** Whether {@code body} holds the calm reserve required for {@code PLAY} / {@code COMFORT} initiation or continuation. */
    public static boolean hasReserve(State s, boolean continuing) {
        return continuing
                ? s.nutrition >= 15 && s.energy >= 15
                : !s.urgentNeed && s.nutrition >= 40 && s.energy >= 35;
    }

    /** Whether {@code watcher} is calm and able to react happily (or gain affinity) as an audience member of a song or rump dance. */
    public static boolean audience(YukkuriEntity watcher, boolean allowBoatPassenger) {
        return audience(snapshot(watcher), allowBoatPassenger);
    }

    /** Pure audience check for a song or rump dance watcher. */
    public static boolean audience(State s, boolean allowBoatPassenger) {
        return s.physicalBase(allowBoatPassenger && s.aboard, false, false)
                && !s.pain && !s.grieving && !s.subdued && !s.frightened && !s.partingGaze && !s.reserved;
    }

    /** Whether a shy dancer would treat {@code watcher} as an awake observing stranger (boat riders included). */
    public static boolean seesAsObserver(YukkuriEntity watcher) {
        return watcher.isAlive() && !watcher.isRemoved() && !watcher.life().isSleeping() && !watcher.inert()
                && (!watcher.isPassenger() || watcher.getVehicle() instanceof SurfaceHost);
    }

    /**
     * Badge arcs drive their own action clips ({@code isCommandPlaying()} may be true mid-beat), so they use this
     * physical check without rejecting their own action clip while still blocking dying, grieving, sedated, carrying,
     * labouring, water, fire, sleeping, panic, and operations.
     */
    public static boolean badgeUsable(YukkuriEntity body) {
        var s = snapshot(body);
        return s.physicalBase(false, true, false) && !s.grieving && !s.carrying && !s.laboring;
    }

    /**
     * True when {@code target} is already being tended, comforted, nuzzled, or toilet-assisted by someone other than {@code asker}.
     * For two adults heading to comfort the same newborn at once, contact holds priority, then lower entity id breaks ties.
     */
    public static boolean beingTended(YukkuriEntity target, YukkuriEntity asker) {
        if (target == null || !target.isAlive()) return false;
        if (target.woundComfort().tendedByOther(asker)) return true;
        if (target.careApproach().heldByOther(asker)) return true;
        if (target.dailyLife().nuzzlingWithOther(asker)) return true;
        boolean askerHolds = asker != null && asker.family().comfortContact() && asker.family().comforting(target);
        return !target.level().getEntitiesOfClass(YukkuriEntity.class, target.getBoundingBox().inflate(8),
                other -> other != asker && other != target && other.isAlive() && other.family().comforting(target)
                        && (other.family().comfortContact()
                        || !askerHolds && (asker == null || !asker.family().comforting(target) || other.getId() < asker.getId()))).isEmpty();
    }
}
