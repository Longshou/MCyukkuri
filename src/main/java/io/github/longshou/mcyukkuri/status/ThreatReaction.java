package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.body.BodyHit;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.component.InterruptContext;
import io.github.longshou.mcyukkuri.entity.component.InterruptPhase;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.event.TerritoryResponse;
import io.github.longshou.mcyukkuri.family.KinWitness;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.human.HumanCommerce;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.DangerMath;
import io.github.longshou.mcyukkuri.perception.DangerMath.HideStep;
import io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence.Fix;
import io.github.longshou.mcyukkuri.settlement.HomeGround;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.perception.VigilanceMath;
import io.github.longshou.mcyukkuri.predator.PreyEyes;
import io.github.longshou.mcyukkuri.settlement.DenBarrier;
import io.github.longshou.mcyukkuri.settlement.DenSeal;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.HookRescueGoal;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.ProtectivePuff;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import java.util.EnumSet;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** The emergency threat response: watch, retreat, hide, and the struck stance. Registered by Reactions as the THREAT goal. */
public final class ThreatReaction {
    public enum Stage { NONE, WATCH, RETREAT, HIDE, STRUCK }
    private final YukkuriEntity y;
    /** Shared den-mouth work for predator alarms and family outings. */
    final DenSeal seal;
    Stage stage = Stage.NONE;
    private LivingEntity closest;
    private double closestDistanceSq;
    private final AbortableIterationConsumer<LivingEntity> consider = this::consider;
    /** The danger this body is aware of lives in {@code y.danger()} (one lasting, saved source of truth). */
    /** The danger known by a report or a blow rather than by this body's own sighting. */
    private UUID heardId;
    /** The point of a harm with no body behind it (a collapse) this body is fleeing from: it retreats at once, there is no one to watch. */
    private UUID pointId;
    private long alarmUntil, noticeUntil, cooldownUntil, lostSince, calmLostSince, alarmReliefRetryAt;
    /** Wait after the presentation arbiter refuses {@code bittersweet.alarm_relief} instead of retrying every tick. */
    private static final int ALARM_RELIEF_RETRY = 10;
    /** Active cornered release so hunger/thirst can eat and drink without restarting hide after 2 s or going blind. */
    private UUID releasedDangerId;
    private boolean releasedForRainPeer;
    private long releasedAt = Long.MIN_VALUE / 2;
    private double releasedDist = Double.POSITIVE_INFINITY;
    /** Prior home-stand decision for one hostile human so steps near the distance threshold do not flip every tick. */
    private UUID standActor;
    private TerritoryResponse.StandState standState;
    /** Who last hurt this body and when: a peer is still coming only while it keeps striking or targeting it. */
    private UUID lastHitBy;
    private long lastHitAt = Long.MIN_VALUE / 2;
    /** The holder this body last took a lesson about (a witnessed blow) and when: the same holder seen again soon is the same incident. */
    private UUID lessonHolder;
    private long lessonAt = Long.MIN_VALUE / 2;
    /** The danger a watching body just spotted and stands startled before, and until when: the flight starts when this ends (see {@link #startle}). */
    private UUID startleFrom;
    private long startleUntil;
    int ticks;
    private HideStep hideStep = HideStep.QUIET;
    private boolean familyAlarmActive, familyFleeSpoken;
    /**
     * The danger this individual last cried out about (or heard of from kin) and when. The same danger is announced
     * once per {@link #SAME_DANGER} ticks: before, a predator lingering nearby set every prey off again every 120
     * ticks and each cry re-warned all kin in earshot (about 70 alarm reactions a minute around one Remilia).
     */
    private UUID knownDanger;
    private long knownAt = Long.MIN_VALUE / 2;
    /** How long a seen predator stays the source after it leaves sight: the same grace the hide stage gives a lost danger. */
    public static final int SIGHT_MEMORY = 80, HEARD = 160;
    static final int SAME_DANGER = 3600;
    /** A peer perceived this close is still on the body, whatever it struck last. */
    private static final double PEER_CLOSE = 3;
    /** How long a danger must stay out of the senses ({@link #source} null) before a body hiding from it calls it gone. */
    public static final int GONE_AFTER = 80;
    /** A young hidden in cover with no caregiver beside it keeps hiding this long after it last made the danger out (a small
     *  body that has nowhere to go waits for its parent), and gives up at the longer cap instead of the usual one. */
    static final int YOUNG_HIDE_HOLD = 600, YOUNG_HIDE_CAP = 2400;
    private final FlightPlanner flight;

    final StruckResponse response;
    ThreatReaction(YukkuriEntity y) {
        this.y = y;
        seal = new DenSeal(y);
        flight = new FlightPlanner(y);
        response = new StruckResponse(y);
    }
    public boolean holdingStance() { return response.active(); }
    /** A struck flight on a lead that pulled the runner up short: the stance is judged again with no way out (see StruckResponse). */
    public boolean heldBack() { return response.heldBack(); }
    public boolean fightingBack() { return response.fighting(); }
    /** Out of a hand that crushed it: how it bore the bruises there is over, and it gets away or crumples (OwnerHandReaction). */
    public void outOfCrushingHand() {
        response.clear("out_of_hand");
        y.setPanicTicks(0);
    }
    public UUID fightingOpponent() { return response.fightingOpponent(); }
    public boolean seesThreat() { return perceived() != null; }
    public YukkuriAction stanceAction() { return response.action(); }
    public FlightPlanner flight() { return flight; }
    LivingEntity peekHomeRequest() { return response.peekHomeRequest(); }
    public boolean hasHomeRequest() { return response.peekHomeRequest() != null; }
    void clearHomeRequest() { response.clearHomeRequest(); }
    void boltFrom(LivingEntity danger) { response.flee(danger, false); }
    /** Its way out is by air; without room to take off it is on foot like anyone's. */
    boolean airEscape(LivingEntity danger) { return danger != null && y.predator().canWithdrawByAir() && y.predator().hasAirExit(); }

    public Stage stage() { return stage; }
    public boolean responding() { return stage != Stage.NONE || wants(); }
    public boolean hiding() { return stage == Stage.HIDE || y.family().carry().lyingLow(); }
    public boolean peeping() { return stage == Stage.HIDE && hideStep == HideStep.PEEP; }
    public DenSeal seal() { return seal; }

    boolean seesPeerFlee(YukkuriEntity peer) {
        return !isPredatorThreat(peer) && peer.fleeing() && Senses.sees(y, peer);
    }

    /** A defender seeing its opponent give up no longer needs to flee that same blow when defence ends.
     * Keep the injury and learned fear. A fresh hit will register the attacker again. */
    public boolean acknowledgeRetreat(YukkuriEntity opponent) {
        if (!opponent.yields() || !Senses.sees(y, opponent)) return false;
        y.danger().forget(opponent.getUUID());
        return true;
    }

    /**
     * The danger this body is aware of now (perceived, or remembered at the point it was last perceived), or null. Its live entity
     * is {@link Fix#live()} only while perceived; every reader that acts on a danger out of sight acts on {@link Fix#at()}.
     */
    public Fix evidence() {
        var fix = remembered();
        return fix == null || !fix.perceived() && stage != Stage.HIDE && fix.distanceSqr(y) >= 576 ? null : fix;
    }
    /**
     * The danger this body still holds in mind however far its last perceived point is (a parent who ran with her young out of its
     * reach hides from it still, until the memory lapses); out of sight it is only {@link Fix#at()}, never the live entity.
     */
    public Fix remembered() {
        if (y.life().isSleeping()) return null;
        return stage == Stage.HIDE ? y.danger().activeFix() : y.danger().threatFix();
    }
    public boolean aware() { return evidence() != null; }
    /** A body fleeing {@code danger} with its young keeps it in mind for the sight memory past the run (it need not see it to hide from it). */
    public void remember(java.util.UUID danger) { y.danger().remember(danger, SIGHT_MEMORY); }
    /** The danger's live entity while this body perceives it, else null. */
    public LivingEntity perceived() {
        var fix = evidence();
        return fix == null ? null : fix.live();
    }
    /** Records the perceived point of a threat (no live entity when out of sight) so flight runs from that point. */
    public void rememberFix(Fix fix) {
        if (y.danger().struckPerceived() && !y.danger().knows(fix.id())) return;
        if (fix.perceived()) {
            var kind = fix.human() ? SourceKind.HUMAN : fix.predator() ? SourceKind.PREDATOR : SourceKind.PEER;
            y.danger().recordSighting(fix.live(), kind, SIGHT_MEMORY, true);
        } else {
            y.danger().recordSightingPoint(fix.id(), fix.at(), SIGHT_MEMORY);
        }
    }
    /** Records only where a non-owner human blow came from when DangerMemory does not already hold it. */
    void noteBlowPoint(LivingEntity danger, int ticks) {
        if (y.pet().ownedBy(danger.getUUID())) return;
        if (!y.danger().knows(danger.getUUID())) y.danger().recordSightingPoint(danger.getUUID(), danger.position(), ticks);
        else y.danger().remember(danger.getUUID(), ticks);
    }
    /**
     * What this body knows of {@code danger} it is in contact with (a blow, a stance): a danger it sees is perceived now; one it no
     * longer sees is the point it last perceived it at; one it neither sees nor holds is unknown (null), never its live position.
     */
    public Fix contact(LivingEntity danger) {
        long now = y.level().getGameTime();
        if (Senses.sees(y, danger)) return Fix.of(danger, now, PunishmentReaction.isHuman(danger), isPredatorThreat(danger));
        var held = y.danger().fixOf(danger.getUUID());
        if (held != null) return held;
        var person = y.person().fix();
        return person != null && person.id().equals(danger.getUUID()) ? person : null;
    }
    public boolean cornered(LivingEntity from) { return flight.cornered(from == null ? null : contact(from)); }
    private Fix take(LivingEntity danger, boolean struck) {
        boolean human = PunishmentReaction.isHuman(danger);
        boolean pred = isPredatorThreat(danger);
        var kind = human ? SourceKind.HUMAN : pred ? SourceKind.PREDATOR : SourceKind.PEER;
        y.danger().recordSighting(danger, kind, human ? ThreatEvidence.LIVE_TICKS : SIGHT_MEMORY, true);
        return y.danger().fixOf(danger.getUUID());
    }
    public String activity() {
        if (seal.pressing()) return Behaviors.NEST_PRESS;
        return switch (stage) {
            case WATCH -> Behaviors.THREAT_WATCH;
            case RETREAT -> flight.cornered(evidence()) ? Behaviors.THREAT_HIDE : Behaviors.THREAT_RETREAT;
            case HIDE -> hideStep == HideStep.PEEP ? Behaviors.THREAT_WATCH
                    : PreyEyes.hides(y.level().getBlockState(y.blockPosition()), y) ? Behaviors.COVER_HIDE : Behaviors.THREAT_HIDE;
            case STRUCK -> Behaviors.STRUCK;
            default -> Behaviors.IDLE;
        };
    }
    String describe() {
        var s = evidence();
        return "threat:" + stage.name().toLowerCase(Locale.ROOT) + (s == null ? "" : " from " + s.id() + (s.perceived() ? "" : " last") + " d=" + Math.round(s.distance(y))) + " seal=" + seal.describe();
    }

    /** Whether {@code p} is a predator this body has to fear, seen or not: free, grown, able, not its housemate and not educated to leave it alone. */
    public boolean couldMenace(YukkuriEntity p) {
        if (!ThreatHide.menacingBody(p.isAlive(), p.isPassenger(), p.inert(), p.family().adult(), p.childhood().nestling())) return false;
        var owner = y.pet().owner();
        if (owner != null && owner.equals(p.pet().owner())) return false;
        return !(p.predator().obedient() && HumanCommerce.protectedAnimal(y));   // an educated predator honours a protected pet
    }
    private boolean menacing(YukkuriEntity p) {
        // Noticed by sight only: awake, in range and view cone, no wall between but the twigs it peeps through.
        return couldMenace(p) && (Senses.sees(y, p) || DenBarrier.peeks(y, p));
    }
    /** Observe a real street act, or a human who is actively remembered as having struck this body or its kin. */
    private boolean menacing(HumanNpc person) {
        return person.streetThreatTo(y) || hostileHuman(person);
    }
    private boolean hostileHuman(LivingEntity person) {
        if (!PunishmentReaction.isHuman(person) || y.pet().ownedBy(person.getUUID())
                || person.isSpectator() || person.isInvisible()) return false;
        if (!y.danger().isHostileThreat(person.getUUID())) return false;
        double speed = 20 * person.getKnownMovement().horizontalDistance();
        return Senses.sees(y, person) || !person.isShiftKeyDown() && speed > .63
                && Senses.hears(y, Senses.soundPoint(person), null, Cue.OWNER_STEP, 2.0);
    }
    private AbortableIterationConsumer.Continuation consider(LivingEntity candidate) {
        boolean predator = candidate instanceof YukkuriEntity;
        boolean menace = predator ? menacing((YukkuriEntity) candidate)
                : candidate instanceof HumanNpc npc ? menacing(npc)
                : candidate instanceof Player player && hostileHuman(player);
        if (menace) {
            double distanceSq = candidate.distanceToSqr(y);
            // The separate queries visited predators first. Keep that priority on an equal distance.
            if (distanceSq < closestDistanceSq
                    || distanceSq == closestDistanceSq && predator && closest instanceof HumanNpc) {
                closest = candidate;
                closestDistanceSq = distanceSq;
            }
        }
        return AbortableIterationConsumer.Continuation.CONTINUE;
    }
    private double alarmRange() {
        var source = evidence();
        return y.life().personality().threatDistance(source == null ? 0 : y.life().personality().fear(source.id()));
    }

    /** Every few ticks: look around, then alarm or notice. */
    void scan() {
        // A rider, a carried young or a mother in labour has no struck goal to end its daze: it takes in the blow from here.
        if (!Reactions.freeToReact(y)) response.dazeOver();
        boolean seated = Reactions.freeInHat(y);
        if (!Reactions.prey(y) && !seated || y.life().isSleeping()) { heardId = null; startleFrom = null; return; }
        var level = (ServerLevel) y.level();
        long now = level.getGameTime();
        if (startleFrom != null && now >= startleUntil) {
            var id = startleFrom;
            startleFrom = null;
            // The flight starts from what it still sees: a danger that left sight in the beat is not fled from by a live reference.
            var fix = y.danger().fixOf(id);
            if (fix != null && fix.perceived() && fix.live().isAlive() && !y.isPanicking()) fleeFromPredator(fix.live());
        }
        closestDistanceSq = Double.MAX_VALUE;
        double sightRange = Senses.sightRange(y, null);
        level.getEntities().get(ThreatCandidates.TYPE, y.getBoundingBox().inflate(sightRange, 6, sightRange), consider);
        LivingEntity best = closest;
        closest = null;
        // The danger already in mind is re-sighted on its own: where it is seen its point moves with it, where it is not the point stays.
        var held = y.danger().focusedEntity();
        if (held != null && held != best && held.isAlive()
                && (held instanceof YukkuriEntity peer ? menacing(peer)
                : held instanceof HumanNpc person ? menacing(person)
                : held instanceof Player player && hostileHuman(player)))
            take(held, y.danger().struckBy(held.getUUID()));
        if (best != null && (y.danger().knows(best.getUUID()) || !y.danger().struckPerceived())) take(best, false);
        if (seated) {
            if (best == null) { calmLostSince = 0; return; }
            double d = Math.sqrt(closestDistanceSq);
            if (!fresh(best, now)) knownAt = now;
            boolean hunting = best instanceof YukkuriEntity predator && predator.predator().active();
            if ((d <= alarmRange() || hunting && d <= Math.max(14, sightRange)) && now >= alarmUntil && !y.isPanicking() && fresh(best, now)) {
                alarmUntil = now + 120;
                know(best, now);
                if (!standsUpTo(best)) fright(best, false, false, false);
                GameplayLog.event(y, "threat", "alarm threat #{} seated=true d={}", best.getId(), String.format(Locale.ROOT, "%.2f", d));
                warnKin(best, false);
            }
            return;
        }
        if (best == null) {
            if (stage == Stage.NONE && familyAlarmActive && evidence() == null
                    && !y.family().carry().bound() && !y.isPanicking()) {
                if (calmLostSince == 0) calmLostSince = now;
                else if (now - calmLostSince > 80) settleFamilyAlarm();
            } else calmLostSince = 0;
            return;
        }
        calmLostSince = 0;
        if (holdingStance()) return;
        double d = Math.sqrt(closestDistanceSq);
        // A known danger still in sight stays known: one that never leaves is announced once, not again and again.
        if (!fresh(best, now)) knownAt = now;
        boolean hunting = best instanceof YukkuriEntity predator && predator.predator().huntingNow();
        boolean hostileHuman = PunishmentReaction.isHuman(best) && y.danger().isHostileThreat(best.getUUID());
        double effectiveAlarm = hostileHuman ? Math.max(12, alarmRange()) : alarmRange();
        if ((d <= effectiveAlarm || hunting && d <= Math.max(14, sightRange)) && now >= alarmUntil && !y.isPanicking() && Reactions.alarmable(y)) {
            alarmUntil = now + (hostileHuman ? 40 : 120);
            // Fleeing again from a danger that is still close is real; crying out and warning everyone again is not.
            boolean fresh = fresh(best, now);
            if (fresh) {
                know(best, now);
                boolean watching = y.component(YukkuriComponents.VIGILANCE).active();
                // One that stands up to the predator warns its kin of it, without the fright and the flight it will not take.
                boolean stands = standsUpTo(best);
                boolean standHome = !stands && standsAtHomeAgainst(best);
                if (PunishmentReaction.isHuman(best) && y.danger().isHostileThreat(best.getUUID())) {
                    commitStandDecision(best, standHome);
                    if (standHome) y.homeTerritory().noticeStand();
                }
                boolean startle = !stands && !standHome && startles(best, d, watching);
                if (!stands && !standHome) fright(best, false, startle, y.expedition().alarm());
                GameplayLog.event(y, "threat", standHome ? "stand ground threat #{} vigilant={} d={}" : "alarm threat #{} vigilant={} d={}",
                        best.getId(), watching, String.format(Locale.ROOT, "%.2f", d));
                if (!standHome && !response.homeTactic(best) && !y.grief().consider(best) && !y.grief().protecting()
                        && !y.kinWitness().engaged() && !y.cannibalism().holdsGroundFrom(best)) {
                    if (startle) startleBeforeFlight(best, d, now);
                    else if (hostileHuman) y.family().carry().startFlight("threat", fixFor(best));
                    else fleeFromPredator(best);
                }
                warnKin(best, false);
            } else if ((d <= 4 || hunting || hostileHuman && d <= 12) && !holdingCorneredRelease(best.getUUID(), d, now)) {
                boolean standHome = standsAtHomeAgainst(best);
                if (hostileHuman) {
                    commitStandDecision(best, standHome);
                    if (standHome) y.homeTerritory().noticeStand();
                }
                if (!standHome) y.expedition().alarm();
                if (!standHome && !response.homeTactic(best) && !y.grief().consider(best) && !y.grief().protecting()
                        && !y.kinWitness().engaged() && !y.cannibalism().holdsGroundFrom(best)) {
                    if (hostileHuman) y.family().carry().startFlight("threat", fixFor(best));
                    else fleeFromPredator(best);
                }
            }
        }
    }
    /** Preserve the existing panic/FleeGoal route for predators; cruel residents use this goal's direct retreat. */
    private void fleeFromPredator(LivingEntity danger) {
        if (danger instanceof YukkuriEntity predator) {
            if (!y.isPanicking() && !y.myon().brave()) y.family().carry().startFlight("predator", fixFor(predator));
            y.frightenFrom(predator);
        }
    }
    /** Current tracked fix for {@code danger}, or a fresh fix marked human/predator when appropriate. */
    public Fix fixFor(LivingEntity danger) {
        long now = y.level().getGameTime();
        var fix = y.danger().fixOf(danger.getUUID());
        return fix != null ? fix : Fix.of(danger, now, PunishmentReaction.isHuman(danger), isPredatorThreat(danger));
    }
    /** Calls kin within earshot to warn of {@code danger} (used when cornered on water). */
    public void cryForHelp(LivingEntity danger) {
        if (danger != null) warnKin(danger, false);
    }
    /** Wakes or remembers a predator perceived during sleep through the shared disturbance path. */
    public void heardPredator(LivingEntity predator, long now) {
        heard(predator, now, HEARD, false, false);
    }
    /** Not yet announced (cried or heard) within {@link #SAME_DANGER} ticks. */
    private boolean fresh(LivingEntity danger, long now) {
        return !danger.getUUID().equals(knownDanger) || now - knownAt >= SAME_DANGER;
    }
    private void know(LivingEntity danger, long now) { knownDanger = danger.getUUID(); knownAt = now; }

    private enum AlarmRole { NONE, PARENT, CHILD }

    private static boolean isPredatorThreat(LivingEntity danger) {
        return danger instanceof YukkuriEntity predator && predator.profile().dangerToYukkuri();
    }
    private boolean standsUpTo(LivingEntity danger) { return isPredatorThreat(danger) && y.myon().brave(); }

    private boolean kinBehindAtHome() {
        return !y.level().getEntitiesOfClass(YukkuriEntity.class, y.getBoundingBox().inflate(8, 3, 8),
                other -> other != y && other.isAlive() && !other.isPassenger() && y.life().canRecognize(other)
                        && Bonds.careOrMate(y, other)).isEmpty();
    }

    private boolean partnerStandingWithYoung(UUID actorId) {
        UUID partnerId = y.family().partner();
        if (partnerId == null || !y.family().carry().flightCandidate()) return false;
        if (!(y.level() instanceof ServerLevel sl) || !(sl.getEntity(partnerId) instanceof YukkuriEntity partner)) return false;
        if (!partner.isAlive() || !partner.homeTerritory().standingAgainst(actorId) || !Senses.sees(y, partner)) return false;
        return !y.homeTerritory().standingAgainst(actorId) || partnerId.compareTo(y.getUUID()) < 0;
    }

    private TerritoryResponse.HomeStand buildHomeStand(LivingEntity danger, boolean kinBehind,
                                                       io.github.longshou.mcyukkuri.perception.DangerMemory.Offense offense) {
        var p = y.life().personality();
        double ownStrength = Math.max(0.0, y.body().healthRatio() * (y.getBbWidth() / 0.65));
        double dist = y.distanceTo(danger);
        return new TerritoryResponse.HomeStand(
                true, y.family().adult(), y.body().weak() || y.body().mold() > 0, y.family().carry().carrying(),
                p.boldness(), p.attachment(), kinBehind, ownStrength, 1.25,
                offense.strength(), offense.sinceHarmTicks(), dist, p.fear(danger.getUUID()));
    }

    private boolean wantsHomeStand(LivingEntity danger) {
        if (danger == null || !PunishmentReaction.isHuman(danger)) return false;
        UUID actorId = danger.getUUID();
        if (!y.family().adult() || y.pet().ownedBy(actorId)
                || y.danger().homeEvacuated() || !HomeGround.inside(y, y.position())) return false;
        if (y.life().homeStand() == null && y.habitat().shelter() == null && HomeGround.anchor(y) == null) return false;
        var offense = y.danger().offenseOf(actorId);
        if (!offense.active() || offense.lethal()) return false;
        Vec3 actorPos = danger.position();
        if (!HomeGround.inside(y, actorPos) && y.position().distanceToSqr(actorPos) > 144.0) return false;
        var in = buildHomeStand(danger, kinBehindAtHome(), offense);
        var prev = actorId.equals(standActor) ? standState : null;
        return TerritoryResponse.shouldHoldFlight(true, partnerStandingWithYoung(actorId), in, prev, offense.blows());
    }

    /** Commits the stand/flee choice for hysteresis once an acting path (alarm, start, or HomeTerritoryGoal) decides. */
    public void commitStandDecision(LivingEntity danger, boolean standing) {
        if (danger == null || !PunishmentReaction.isHuman(danger)) return;
        UUID actorId = danger.getUUID();
        var offense = y.danger().offenseOf(actorId);
        if (!offense.active() || offense.lethal()) {
            if (actorId.equals(standActor)) { standActor = null; standState = null; }
            return;
        }
        standActor = actorId;
        standState = new TerritoryResponse.StandState(standing, y.distanceTo(danger), kinBehindAtHome(), offense.blows());
    }

    /** Shared home-stand decision: holds flight only when HomeTerritoryGoal can and will act for this body now. */
    public boolean standsAtHomeAgainst(LivingEntity danger) {
        return danger != null && PunishmentReaction.isHuman(danger)
                && y.homeTerritory().canStandNow(danger) && wantsHomeStand(danger);
    }

    private boolean standsAtHomeAgainst(Fix fix) {
        return fix != null && fix.human() && standsAtHomeAgainst(fix.live());
    }

    private boolean holdingCorneredRelease(UUID id, double dist, long now) {
        if (releasedDangerId == null || now >= cooldownUntil) {
            releasedDangerId = null;
            releasedForRainPeer = false;
            return false;
        }
        if (id == null || !id.equals(releasedDangerId)) return false;
        boolean freshHit = id.equals(lastHitBy) && now - lastHitAt < ThreatHide.FRESH_HIT && lastHitAt > releasedAt;
        boolean hold = releasedForRainPeer
                ? ThreatHide.staysReleasedForRainPeer(now - releasedAt, ThreatHide.CORNERED_COOLDOWN, dist, PEER_CLOSE, freshHit)
                : ThreatHide.staysReleased(now - releasedAt, ThreatHide.CORNERED_COOLDOWN, dist, releasedDist, freshHit);
        if (!hold) {
            releasedDangerId = null;
            releasedForRainPeer = false;
            cooldownUntil = now;
            return false;
        }
        return true;
    }

    private void releaseCornered(Fix s, long now) { releaseCornered(s, now, false); }
    private void releaseCornered(Fix s, long now, boolean rainPeer) {
        settleFamilyAlarm();
        if (s == null) {
            flight.threatLost();
            releasedDangerId = null;
            releasedForRainPeer = false;
            releasedAt = Long.MIN_VALUE / 2;
            releasedDist = Double.POSITIVE_INFINITY;
            end(ThreatHide.releaseCooldown(false));
            return;
        }
        releasedDangerId = s.id();
        releasedForRainPeer = rainPeer && !s.predator() && !s.human();
        releasedAt = now;
        releasedDist = s.distance(y);
        end(ThreatHide.releaseCooldown(true));
    }

    private AlarmRole familyAlarmRole() {
        var box = y.getBoundingBox().inflate(16, 6, 16);
        if (y.family().adult()) {
            for (var other : y.level().getEntitiesOfClass(YukkuriEntity.class, box,
                    o -> o != y && o.isAlive() && !o.family().adult()
                            && (Bonds.parentOf(y, o) || y.family().caresFor(o))
                            && Recognition.recognizes(y, o))) {
                return AlarmRole.PARENT;
            }
            return AlarmRole.NONE;
        }
        for (var other : y.level().getEntitiesOfClass(YukkuriEntity.class, box,
                o -> o != y && o.isAlive()
                        && (Bonds.parentOf(o, y) || y.family().isActiveFoster(o))
                        && Recognition.recognizes(y, o))) {
            return AlarmRole.CHILD;
        }
        return AlarmRole.NONE;
    }

    private void settleFamilyAlarm() {
        if (!familyAlarmActive) return;
        if (familyAlarmRole() == AlarmRole.NONE) {
            familyAlarmActive = false;
            familyFleeSpoken = false;
            calmLostSince = 0;
            alarmReliefRetryAt = 0;
            return;
        }
        // Relief comes once the fright has passed its peak (T1/T5): a body still at peak terror cowers on and says it later.
        if (!y.quiet() || y.mind().feeling().untilEased() > 0) return;
        long now = y.level().getGameTime();
        if (now < alarmReliefRetryAt) return;
        if (!Performances.play(y, "bittersweet.alarm_relief", Facts.of("family_alarm_calm"))) {
            alarmReliefRetryAt = now + ALARM_RELIEF_RETRY;
            return;
        }
        GameplayLog.event(y, "threat", "family alarm settled role={}", familyAlarmRole());
        familyAlarmActive = false;
        familyFleeSpoken = false;
        calmLostSince = 0;
        alarmReliefRetryAt = 0;
    }

    /**
     * A body that spots a hunting predator while watching (user 2026-12-07: no dry switch from looking around to running) stands
     * startled for a beat first: the startle clip, a surprised face and the fright line, then the flight. Not when the danger is
     * already close (no time for it: {@link VigilanceMath#STARTLE_MIN_DISTANCE}) or the body has young to gather (their alarm runs
     * its own call and flight).
     */
    private boolean startles(LivingEntity danger, double distance, boolean watching) {
        return (watching || y.expedition().active()) && isPredatorThreat(danger) && distance >= VigilanceMath.STARTLE_MIN_DISTANCE
                && familyAlarmRole() == AlarmRole.NONE && !y.family().carry().carrying();
    }

    private void startleBeforeFlight(LivingEntity danger, double distance, long now) {
        int hold = VigilanceMath.startleTicks(y.life().personality().boldness());
        startleFrom = danger.getUUID();
        startleUntil = now + hold;
        alarmUntil = Math.max(alarmUntil, startleUntil);
        GameplayLog.event(y, "threat", "startle before flight threat #{} hold={} d={}",
                danger.getId(), hold, String.format(Locale.ROOT, "%.2f", distance));
    }

    private void fright(LivingEntity danger, boolean notice, boolean startle, boolean expedition) {
        fright(danger, notice, startle, expedition, false);
    }

    private void fright(LivingEntity danger, boolean notice, boolean startle, boolean expedition, boolean warning) {
        boolean predator = isPredatorThreat(danger);
        y.mind().feltWithStimulus(EmotionEvent.FRIGHTENED,
                predator ? 0.95f : 0.55f, predator ? 0.90f : 0.75f, false,
                predator ? "predator" : "scare",
                PunishmentReaction.isHuman(danger) ? danger.getUUID() : null);
        AlarmRole role = predator ? familyAlarmRole() : AlarmRole.NONE;
        String event = switch (role) {
            case PARENT -> "family_alarm_call";
            case CHILD -> "family_alarm_answer";
            case NONE -> "afraid_threat";
        };
        familyAlarmActive = role != AlarmRole.NONE;
        familyFleeSpoken = false;
        calmLostSince = 0;
        // Clear stale idle chatter when a real threat hits (T4), and match the body's own panic face (babies cry on alarm too).
        if (y.life().mealTicks() > 0) y.life().interrupt();
        // A guard's warning/shoo drives a thief off without making it spit what it just stole (Expulsion contract); real danger still spits.
        if (!warning) y.component(YukkuriComponents.MOUTH).spitForAlarm("threat");
        y.interruptSpeech();
        if (expedition && (!notice || danger == perceived()))
            Performances.play(y, "fear.explore_danger", Facts.of(event).band(y.life().personality().temperament().is(Gate.TIMID) ? "timid" : "").to(danger));
        else if (startle) Performances.play(y, "fear.watch_startle", Facts.of("watch_startle").to(danger));
        else if (notice) Performances.play(y, "fear.alarm_notice", Facts.of(event).band(y.panicBand()).to(danger),
                danger.getUUID().equals(heardId) ? Performances.notice(y) : 0);
        else Performances.play(y, "fear.alarm_flight", Facts.of(event).band(y.panicBand()).to(danger));
    }

    /** Kin and friends within earshot learn of the danger even without seeing it; those who already know are not told again. */
    void warnKin(LivingEntity danger, boolean hurt) {
        long now = y.level().getGameTime();
        for (var witness : Senses.witnesses((ServerLevel) y.level(), y.getEyePosition(), null, Cue.THREAT_ALARM, y)) {
            var z = witness.body();
            if ((!Reactions.prey(z) && !Reactions.freeInHat(z)) || !Reactions.kin(y, z) && !y.component(YukkuriComponents.COMPANION_MEMORY).together(z)) continue;
            if (!hurt && PunishmentReaction.isHuman(danger) && z.status().identity().companion()) continue;
            if (PunishmentReaction.decidesAsPlantParent(z, y, danger) && Senses.perceivedHarm(z, y, danger)) continue;
            // A parent paying penance to the owner who strikes its young answers through the penance, not by fleeing the owner.
            if (z.pet().conscience().payingTo(danger) && ProtectivePuff.parentOf(y, z)) continue;
            // Nor does one that stands up for its kin or pleads for it (family/KinWitness): it stays where it stands.
            if (z.kinWitness().answers(y, danger)) continue;
            z.status().reactions().threat().heard(danger, now, HEARD, false, hurt);
        }
    }
    void heard(LivingEntity danger, long now) { heard(danger, now, HEARD, false, false); }
    /**
     * Someone chisels at this body frozen stiff: it takes no blow and answers nothing, but its kin within earshot learn who it is
     * and non-kin sight witnesses learn fear too (the one entry for every swing; the sight of the break itself is {@code FamilyLife#died}).
     */
    public void chiselled(LivingEntity actor) {
        warnKin(actor, true);
        LearnedFear.witnessed(y, actor, "chisel");
        if (PunishmentReaction.isHuman(actor)) {
            for (var witness : Senses.witnesses((ServerLevel) y.level(), y.getEyePosition(), null, Cue.THREAT_ALARM, y)) {
                if (witness.body() != y && witness.body() != actor) witness.body().person().harmed(actor, y);
            }
        }
    }
    /** A guard's visible warning or shoo. The threat goal drives the body off without dropping loot already in its mouth. */
    public void warnedBy(LivingEntity guard) {
        long now = y.level().getGameTime();
        cooldownUntil = now;
        heard(guard, now, HEARD, true, false);
    }
    /** The one that just hurt this body: recorded in DangerMemory (human blows go through PunishmentReaction.recordHuman). */
    private void attackedBy(LivingEntity danger, float loss) {
        long now = y.level().getGameTime();
        boolean pred = isPredatorThreat(danger);
        y.danger().recordHarm(danger, pred ? SourceKind.PREDATOR : SourceKind.PEER, loss, "struck_me", true, Senses.sees(y, danger));
        if (HomeGround.harmAtHome(y, y.blockPosition())) {
            y.danger().recordHomeHarm(y.blockPosition(), loss, false);
            // Predator hits are already reported to SettlementData by Migration.attacked with its cooldown.
        }
        heardId = danger.getUUID();
        lastHitBy = danger.getUUID();
        lastHitAt = now;
        releasedDangerId = null;
        releasedForRainPeer = false;
        know(danger, now);
        cooldownUntil = now;
    }

    /**
     * A harm with no body behind it fell where this body perceived it, at {@code at} (a burrow collapse, falling debris): the body
     * takes the point as its danger and retreats from it through the ordinary flight, with nothing to watch or turn on.
     */
    public void harmAt(Vec3 at) {
        if (!Reactions.free(y)) return;
        long now = y.level().getGameTime();
        var source = new UUID(BlockPos.containing(at).asLong(), 0);
        y.danger().recordPoint(source, at, HEARD);
        heardId = pointId = source;
        cooldownUntil = now;
        y.expedition().alarm();
        y.mind().felt(EmotionEvent.FRIGHTENED);
    }

    /** Takes a lesson about {@code holder} unless this body took one from it within {@code window} (its own hit by it counts as one). */
    boolean takeLesson(UUID holder, long now, long window) {
        if (holder.equals(lastHitBy) && now - lastHitAt < window || holder.equals(lessonHolder) && now - lessonAt < window) return false;
        lessonHolder = holder;
        lessonAt = now;
        return true;
    }

    /** A peer is still coming at this body: it struck it within the last beat, or it stands within a strike of it in plain sight. */
    private boolean pursuing(Fix peer, long now) {
        return peer.id().equals(lastHitBy) && now - lastHitAt < ThreatHide.FRESH_HIT
                || peer.perceived() && peer.distanceSqr(y) < PEER_CLOSE * PEER_CLOSE;
    }

    public void struck(DamageSource source, float loss, BodyHit.Kind kind, String incident) {
        if (y.isAlive()) y.interrupt(InterruptContext.hurt(source), InterruptPhase.AFTER_DANGER_STRIKE);
        if (y.isAlive() && !y.body().dying()) {
            y.component(YukkuriComponents.MOUTH).spitForAlarm("struck");
            y.interruptSpeech();
        }
        var actor = source.getEntity() instanceof LivingEntity other && other != y ? other : null;
        boolean homeResponse = actor != null && (seal.holdsThroughHit() || response.leadingFrom(actor));
        seal.struck(actor);
        boolean human = PunishmentReaction.isHuman(actor);
        int before = 0;
        if (actor != null) {
            if (!human) attackedBy(actor, loss);
            else if (!y.pet().ownedBy(actor.getUUID())) {
                long now = y.level().getGameTime();
                heardId = actor.getUUID();
                lastHitBy = actor.getUUID();
                lastHitAt = now;
                releasedDangerId = null;
                releasedForRainPeer = false;
                if (actor.getUUID().equals(standActor)) { standActor = null; standState = null; }
                know(actor, now);
                cooldownUntil = now;
            }
            KinWitness.struck(y, actor);
            warnKin(actor, true);
            for (var bystander : y.level().getEntitiesOfClass(YukkuriEntity.class, y.getBoundingBox().inflate(8.0, 3, 8.0),
                    b -> b != y && b != actor && b.isAlive() && b.life().isSleeping() && !Bonds.careOrMate(b, y)))
                bystander.life().feelDisturbance(actor, 1.35, 8.0, io.github.longshou.mcyukkuri.life.SleepWakeMath.WakeCause.ALARM);
            if (actor instanceof Player player) HumanNpc.witnessedStreetHurt(y, player);
            if (human) before = PunishmentReaction.recordHuman(y, actor, incident, loss);
            else if (loss > 0 && !(kind == BodyHit.Kind.BITE_WOUND && actor instanceof YukkuriEntity peer
                    && peer.sanction().target() == y)) LearnedFear.witnessed(y, actor, "hurt");
        }
        if (!y.isAlive()) return;
        boolean dazed = y.life().dazedFromStrike();
        // Parents who see the blow draw at once; a sleeper does not yet know what hit it, so its own answer waits out the daze.
        boolean puff = !human && ProtectivePuff.witnessedHit(y, actor, !homeResponse && !dazed);
        if (!human) y.life().personality().hurt(actor == null ? null : actor.getUUID());
        if (y.body().dying()) return;
        // A broken mind takes the blow where it stands: damage and knockback stay, but no flight, puff, stand or flinch face.
        if (y.mind().nonYukkuri()) {
            response.clear("struck");
            y.setPanicTicks(0);
            GameplayLog.event(y, "threat", "struck stance=BROKEN attacker={} loss={}", actor == null ? "none" : actor.getUUID(), loss);
            return;
        }
        if (human && loss > 0) y.mind().shockOnly(EmotionEvent.FRIGHTENED, EmotionEvent.FRIGHTENED.delta(),
                "owner_act:" + actor.getUUID() + ":" + y.level().getGameTime(), actor.getUUID());
        SurfaceApproach.halt(y);
        // A blow on a pet at its secret act (or one that denied) is the catch; the penance then takes the blow as its verdict.
        if (human) y.pet().conscience().interrupted(actor, "blow");
        if (human && y.pet().conscience().taking(actor)) {
            // The owner's blow on a caught pet is its punishment, taken like the scold: no flight, no angry puff; the penance answers it.
            y.pet().conscience().judged(actor, io.github.longshou.mcyukkuri.pet.rules.Penance.Verdict.PUNISHED, true);
            response.clear("struck");
            y.setPanicTicks(0);
            GameplayLog.event(y, "threat", "struck stance=TAKEN attacker={} loss={} cause=penance", actor.getUUID(), loss);
            return;
        }
        if (y.shellRetracts()) {
            response.clear("struck");
            if (actor != null) y.setLastHurtByMob(actor);
            if (human) y.mind().feeling().frightened(EmotionCourse.FIRM_FRIGHT);
            int hold = y.shellRetraction().struckHold(112);
            y.setPanicTicks(hold);
            y.shellRetraction().tick(hold);
            return;
        }
        if (dazed && !homeResponse) {
            unanswered = source;
            if (human && loss > 0 && y.pet().ownedBy(actor.getUUID()) && loss >= unansweredDiscipline) {
                unansweredDiscipline = loss;
                unansweredDisciplineActor = actor;
            }
        } else {
            unanswered = null;
            clearDeferredDiscipline();
        }
        if (!homeResponse && !dazed && answers(source, actor, puff)) {
            response.clear("struck");
            y.setPanicTicks(0);
            return;
        }
        if (actor == null && source.is(DamageTypeTags.IS_FALL)) {
            // Its own fall has no one to run from: it stays where it landed and plays the fall (the bold ache and try to rise, the timid cry),
            // and whoever perceives it comes (the parent's visit, PredatorLife#groundVisit).
            response.clear("struck");
            y.setPanicTicks(0);
            boolean bold = y.life().personality().boldness() >= 50;
            if (Performances.play(y, bold ? "sad.wound_ache" : "sad.newborn_dropped", Facts.of("wounded_fall"))) y.childhood().cryOut();
            GameplayLog.event(y, "threat", "struck stance=STAY cause=fall loss={} boldness={}", loss, y.life().personality().boldness());
            return;
        }
        if (actor == null && source.is(DamageTypes.FALLING_BLOCK) && source.getSourcePosition() != null) {
            // Debris that came down on it: no one to run from, so it leaves the place it fell.
            response.clear("struck");
            y.setPanicTicks(0);
            harmAt(source.getSourcePosition());
            GameplayLog.event(y, "threat", "struck stance=FLEE cause={} loss={} from={}", source.getMsgId(), loss, BlockPos.containing(source.getSourcePosition()));
            return;
        }
        if (actor == null) {
            response.flee(null, loss > 0);
            GameplayLog.event(y, "threat", "struck stance=FLEE cause={} loss={}", source.getMsgId(), loss);
        } else {
            var choice = response.decide(actor, loss, kind);
            if (human) logHuman(actor, incident, before, choice);
            // The owner's blow on its own pet (a flick, a strike, a slap of the hand) is a beat of the aftermath: after a scold it wails.
            // If woken into a daze by the blow, hold it until the head clears so wake_dazed plays first.
            // A pet that stands defiant (PUFF_FIGHT) keeps its anger rather than switching into a disciplined grief/terror beat.
            // In the owner's crushing hand it has none to keep.
            if (human && loss > 0 && !dazed && (choice != StruckStance.PUFF_FIGHT || y.operations().squeezedInHand()))
                y.mind().feeling().disciplined(actor, EmotionCourse.Discipline.BLOW, EmotionCourse.Discipline.blow(loss));
        }
    }

    /** The blow that woke it, whose answer (and any owner discipline aftermath) waits for its head to clear. */
    private DamageSource unanswered;
    private float unansweredDiscipline;
    private LivingEntity unansweredDisciplineActor;
    /** The answers that take the body over in place of a struck stance: its puff, a hunter's or a fighter's counter, a Myon's stand. */
    private boolean answers(DamageSource source, LivingEntity actor, boolean puff) {
        return puff || actor instanceof YukkuriEntity peer && (y.profile().dangerToYukkuri()
                ? y.predator().retaliate(peer) : !peer.profile().dangerToYukkuri() && y.getVariant() != YukkuriVariant.MYON
                && !y.newbornStage() && y.groupInteraction().defense().respond(peer)) || y.myon().standGround(source);
    }
    /** Replays any deferred owner-blow discipline beat once the waking daze clears. */
    void replayDiscipline(LivingEntity actor) {
        float loss = unansweredDiscipline;
        var by = unansweredDisciplineActor;
        clearDeferredDiscipline();
        if (loss > 0 && by != null && by.isAlive() && by.level() == y.level())
            y.mind().feeling().disciplined(by, EmotionCourse.Discipline.BLOW, EmotionCourse.Discipline.blow(loss));
    }
    void clearDeferredDiscipline() { unansweredDiscipline = 0; unansweredDisciplineActor = null; }
    /** Its head has cleared: true when it now answers the one who woke it with a blow as an awake body would. */
    boolean answersAfterDaze(LivingEntity actor) {
        var source = unanswered;
        unanswered = null;
        return source != null && source.getEntity() == actor
                && answers(source, actor, !PunishmentReaction.isHuman(actor) && ProtectivePuff.answer(y, actor));
    }

    void humanIncident(LivingEntity actor, String incident) {
        int before = PunishmentReaction.recordHuman(y, actor, incident, 0);
        if (!y.isAlive() || y.body().dying()) return;
        y.interruptSpeech();
        logHuman(actor, incident, before, response.decide(actor, 0));
    }

    private void logHuman(LivingEntity actor, String incident, int before, StruckStance choice) {
        String name = switch (choice) {
            case FLEE -> "ESCAPE";
            case PUFF_FIGHT -> "DEFIANT";
            default -> choice.name();
        };
        GameplayLog.event(y, "punishment", "victim actor={} incident={} response={} fear={} -> {} health={}",
                actor.getUUID(), incident, name, before, y.life().personality().fear(actor.getUUID()), y.getHealth());
    }
    private void heard(LivingEntity danger, long now, int window, boolean warning, boolean hurt) {
        if (danger == y || !danger.isAlive()) return;
        if (y.life().isSleeping() && !y.life().wakeForAlarm(danger, warning ? "territory_warn" : "kin_alarm")) return;
        // Own owner's discipline stays under OwnerFear, never entered as a hostile danger by a sibling's cry.
        if (!y.pet().ownedBy(danger.getUUID()) && (!y.danger().perceivedNow() || y.danger().knows(danger.getUUID()))) {
            boolean human = PunishmentReaction.isHuman(danger);
            boolean pred = isPredatorThreat(danger);
            var kind = human ? SourceKind.HUMAN : pred ? SourceKind.PREDATOR : SourceKind.PEER;
            if (warning && Senses.sees(y, danger))
                y.danger().recordSighting(danger, kind, window, true);
            else
                y.danger().recordCry(danger, kind, window, hurt && !warning);
            heardId = danger.getUUID();
        }
        boolean stands = standsUpTo(danger);
        boolean expedition = !stands && y.expedition().alarm();
        if (!fresh(danger, now)) return;
        know(danger, now);
        if (!stands && !y.life().dazed() && now >= noticeUntil && stage == Stage.NONE) { noticeUntil = now + 400; fright(danger, true, false, expedition, warning); }
    }

    boolean wants() {
        if (holdingStance()) return Reactions.freeToReact(y) && !y.isPanicking();
        var s = evidence();
        // A body struck still by a death in its sight (the bereaved shock, deep bonds only: YukkuriEntity#bereave) grieves first and
        // only then turns to the danger by its numbers (P2); a blow on it still answers through the struck stance.
        if (s == null || !Reactions.free(y) || s.human() && (y.isLeashed() || y.pet().ownedBy(s.id())
                || !y.danger().isHostileThreat(s.id()) && !s.id().equals(heardId)
                        && !(s.live() instanceof HumanNpc npc && npc.streetThreatTo(y))) || y.grief().protecting()
                || y.cannibalism().holdsGroundFrom(s.live()) || s.predator() && y.myon().brave() || standsAtHomeAgainst(s)
                || y.groupInteraction().defense().active() || y.myon().fighting() || y.isPanicking()
                || y.bereaving() || y.kinWitness().engaged()
                || y.family().carry().shelteredFrom(s)) return false;
        long now = y.level().getGameTime();
        if (now < cooldownUntil) {
            if (holdingCorneredRelease(s.id(), s.distance(y), now)) return false;
            if (now < cooldownUntil) return false;
        } else if (releasedDangerId != null) {
            releasedDangerId = null;
            releasedForRainPeer = false;
        }
        return stage != Stage.NONE || s.distanceSqr(y) <= alarmRangeSq() || s.id().equals(heardId)
                || y.danger().isHostileThreat(s.id());
    }
    /** The squared distance within which a seen danger is worth answering: today's 16 blocks, or the body's own
     *  (possibly vigilance-widened) sight range if wider. */
    private double alarmRangeSq() { return Math.pow(Math.max(16, Senses.sightRange(y, null)), 2); }
    boolean keeps() {
        if (stage == Stage.STRUCK || holdingStance()) return Reactions.freeToReact(y) && !y.isPanicking();
        // A death seen mid-flight stops the flight for the shock too (P2, see wants); the flight starts again after it.
        var s = evidence();
        return stage != Stage.NONE && Reactions.free(y) && !y.bereaving() && !y.kinWitness().engaged()
            && !(s != null && s.human() && (y.isLeashed() || y.pet().ownedBy(s.id())
                || !y.danger().isHostileThreat(s.id()) && !s.id().equals(heardId)
                        && !(s.live() instanceof HumanNpc npc && npc.streetThreatTo(y)))) && !y.grief().protecting()
            && !y.cannibalism().holdsGroundFrom(s == null ? null : s.live()) && !(s != null && s.predator() && y.myon().brave())
            && !standsAtHomeAgainst(s)
            && !y.groupInteraction().defense().active() && !y.myon().fighting()
            && !y.isPanicking() && !y.family().carry().shelteredFrom(s); }
    void start() {
        if (holdingStance()) { stage = Stage.STRUCK; return; }
        // Seeing the source of a warning is enough to retreat; unseen warnings retain the short listening phase.
        var fix = evidence();
        var danger = fix == null ? null : fix.live();
        seal.reset();
        if (danger != null && PunishmentReaction.isHuman(danger) && y.danger().isHostileThreat(danger.getUUID())) {
            boolean standHome = standsAtHomeAgainst(danger);
            commitStandDecision(danger, standHome);
            if (standHome) { y.homeTerritory().noticeStand(); return; }
        }
        if (danger != null && response.homeTactic(danger)) {
            if (y.expedition().active()) notice(fix);
            stage = Stage.STRUCK;
            return;
        }
        stage = fix != null && fix.id().equals(pointId) || danger != null && y.hasLineOfSight(danger) ? Stage.RETREAT : Stage.WATCH;
        ticks = 0; lostSince = 0;
        GameplayLog.limited(y, "threat", "start", 1200, "response started source={} stage={}",
                fix == null ? null : fix.id(), stage);
        y.life().interrupt();
        if (fix == null) y.family().carry().startFlight("threat", null);
        else y.grief().protectOrFlee("threat", fix);
        notice(evidence());
        if (stage == Stage.RETREAT && danger != null && !y.grief().protecting() && !y.cannibalism().holdsGroundFrom(danger)) y.mind().feeling().fledFrom(danger);
    }
    private void notice(Fix fix) {
        var s = fix == null ? null : fix.live();
        if (s == null) return;
        long now = y.level().getGameTime();
        boolean expedition = y.expedition().alarm();
        // Already cried out about (scan) or heard of (kin): no second start for the same danger.
        if (now >= noticeUntil && fresh(s, now)) {
            noticeUntil = now + 400; fright(s, true, false, expedition);
            // WATCH can notice a visible predator before the scan reaches its flight threshold.
            if (expedition && stage == Stage.WATCH && startles(s, y.distanceTo(s), false))
                startleBeforeFlight(s, y.distanceTo(s), now);
            // The cry is heard by kin in earshot, as the sight scan's own alarm is.
            warnKin(s, false);
        }
        know(s, now);
    }
    /** The bound flight with the young is over: the response to the same danger may start again at once. */
    public void resume() { releasedDangerId = null; releasedForRainPeer = false; cooldownUntil = 0; }
    void end(int cooldown) {
        if (stage == Stage.STRUCK) response.clear("goal_end");
        flight.forgetRoute();
        y.family().carry().endFlight();
        if (!y.isPanicking() || !seal.committedTo(y.getLastHurtByMob())) seal.reset();
        if (stage != Stage.NONE) GameplayLog.limited(y, "threat", "end", 1200,
                "response ended stage={} phaseTicks={} cooldown={}", stage, ticks, cooldown);
        stage = Stage.NONE; ticks = 0; hideStep = HideStep.QUIET; cooldownUntil = y.level().getGameTime() + cooldown;
        y.getNavigation().stop();
    }

    void tick() {
        if (stage == Stage.STRUCK || holdingStance()) {
            stage = Stage.STRUCK;
            if (!response.tick()) end(100);
            return;
        }
        ticks++;
        var s = evidence();
        long now = y.level().getGameTime();
        if (s != null) {
            if (s.perceived()) y.getLookControl().setLookAt(s.live(), 30, 30);
            else y.getLookControl().setLookAt(s.at().x, s.at().y + 1, s.at().z, 30, 30);
        } else if (seal.active()) seal.abort("danger_lost");
        // The startle beat of a watching body: it stands (looking at what it spotted) until the scan starts the flight.
        if (startleFrom != null && now < startleUntil) { y.getNavigation().stop(); return; }
        // Let a knocked-tumbling body finish its airborne flip, ground roll and righting settle before steering its flight.
        if (y.component(YukkuriComponents.BODY_ROLL).tumbling()) { y.getNavigation().stop(); return; }
        if (s == null || !s.perceived() && s.distanceSqr(y) > 576) { if (lostSince == 0) lostSince = now; } else lostSince = 0;
        switch (stage) {
            case WATCH -> {
                y.getNavigation().stop();
                if (s == null) { end(20); return; }
                if (ticks >= 25) {
                    stage = Stage.RETREAT; ticks = 0;
                    if ((s.predator() || s.human() && y.danger().isHostileThreat(s.id())) && !y.myon().brave() && !y.family().carry().bound())
                        y.family().carry().startFlight(s.predator() ? "predator" : "threat", s);
                    if (s.perceived()) y.mind().feeling().fledFrom(s.live());
                }
            }
            case RETREAT -> {
                if (s == null) { enterHide(null, false, "lost"); return; }
                // A seal under way carries its own memory of the danger (DenSeal#drive) while the work at the mouth hides it from sight.
                if ((s.perceived() || seal.active()) && seal.drive(s.live())) return;
                double d = s.distance(y);
                if (safeAt(s)) { enterHide(s, false, "safe"); return; }
                if (familyAlarmActive && !familyFleeSpoken && s.predator()
                        && familyAlarmRole() != AlarmRole.NONE && !y.waitsToSay("family_alarm_flee")) {
                    y.speakResolved("family_alarm_flee", spoken -> { if (spoken) familyFleeSpoken = true; });
                }
                flight.flee(s);
                boolean chased = s.perceived() && d <= 14;
                if (flight.cornered(s) || d > 22 || !chased && (d > 16 || ticks > 400 && d > 12)) {
                    enterHide(s, flight.cornered(s), d > 22 ? "far" : chased ? "cornered" : "out_of_reach");
                }
            }
            case HIDE -> {
                if (s != null && (s.perceived() || seal.active()) && seal.drive(s.live())) return;
                boolean waiting = youngWaitingInCover();
                boolean cornered = s != null && flight.fleeBlocked(s) && !safeAt(s);
                boolean peer = s != null && !s.human() && !s.predator();
                boolean peerScuffle = peer && !pursuing(s, now);
                boolean closeOrPursuing = s != null && ThreatHide.closeForRain(peer, s.perceived(), s.distance(y), PEER_CLOSE, pursuing(s, now));
                boolean rainExposed = Sky.rainOn(y);
                long sinceHit = now - lastHitAt;
                int hideTarget = y.danger().hideTicks(s == null ? null : s.id(), HomeGround.harmAtHome(y, y.blockPosition()), cornered);
                if (waiting) hideTarget = Math.max(hideTarget, YOUNG_HIDE_HOLD);
                hideStep = DangerMath.hideStep(ticks, hideTarget);
                // 4-block hysteresis band (RETREAT hides at >16, HIDE re-retreats at <=12) prevents ping-pong.
                if (s != null && s.perceived() && s.distanceSqr(y) <= 144 && !safeAt(s)) {
                    if (hideStep == HideStep.PEEP || s.distanceSqr(y) <= 100 || !cornered) {
                        if ((s.predator() || s.human() && y.danger().isHostileThreat(s.id())) && !y.myon().brave() && !y.family().carry().bound())
                            y.family().carry().startFlight(s.predator() ? "predator" : "threat", s);
                        if (flight.flee(s)) { stage = Stage.RETREAT; ticks = 0; hideStep = HideStep.QUIET; return; }
                    }
                }
                // A body that cannot flee must not starve or parch in a corner: hunger/thirst lower the wait and keep it free up to 30 s unless danger closes in.
                boolean urgent = y.life().hasUrgentNeed() || y.life().dryness() >= YukkuriLife.THIRST_THRESHOLD;
                float pressure = ThreatHide.needPressure(y.life().nutrition(), y.life().dryness(), YukkuriLife.THIRST_THRESHOLD);
                switch (ThreatHide.release(ticks, peerScuffle, cornered, urgent, pressure, sinceHit)) {
                    case PEER_SCUFFLE -> { settleFamilyAlarm(); flight.threatLost(); end(ThreatHide.PEER_COOLDOWN); return; }
                    case URGENT, CORNERED_CAP -> { releaseCornered(s, now); return; }
                    case NONE -> { }
                }
                if (ThreatHide.releaseForRain(ticks, y.life().wetness(), rainExposed, closeOrPursuing, sinceHit)) {
                    releaseCornered(s, now, peer);
                    return;
                }
                if (hideStep == HideStep.STEP_OUT && !y.family().adult() && ticks < hideTarget + 200 && adultCaregiverHiding()) {
                    y.getNavigation().stop();
                    return;
                }
                boolean harmed = y.danger().hasHarm(s == null ? null : s.id());
                boolean gone = lostSince != 0 && now - lostSince > (harmed ? hideTarget : waiting ? YOUNG_HIDE_HOLD : GONE_AFTER);
                if (ticks >= hideTarget || gone) {
                    if (ThreatHide.releaseForRain(hideTarget, y.life().wetness(), rainExposed, closeOrPursuing, sinceHit)) {
                        releaseCornered(s, now, peer);
                    } else {
                        settleFamilyAlarm();
                        flight.threatLost();
                        end(100);
                    }
                    return;
                }
                y.getNavigation().stop();
            }
            default -> { }
        }
    }
    /** A young that lies hidden in cover deep enough for its own height with no parent or carer within 4 blocks: it stays down
     *  and still until one comes back (or it sees the danger is gone), rather than wandering out while the hunter is near. */
    private boolean youngWaitingInCover() {
        if (y.family().adult() || !PreyEyes.hides(y.level().getBlockState(y.blockPosition()), y)) return false;
        return y.level().getEntitiesOfClass(YukkuriEntity.class, y.getBoundingBox().inflate(4, 2, 4),
                o -> o != y && o.isAlive() && o.family().adult() && (Bonds.parentOf(o, y) || o.family().caresFor(y))).isEmpty();
    }
    private void enterHide(Fix s, boolean cornered, String reason) {
        stage = Stage.HIDE;
        ticks = 0;
        hideStep = HideStep.QUIET;
        int target = y.danger().hideTicks(s == null ? null : s.id(), HomeGround.harmAtHome(y, y.blockPosition()), cornered);
        GameplayLog.event(y, "threat", "threat hide begun reason={} cornered={} target={} at={}",
                reason, cornered, target, GameplayLog.at(y.position()));
    }
    private boolean adultCaregiverHiding() {
        return !y.level().getEntitiesOfClass(YukkuriEntity.class, y.getBoundingBox().inflate(8, 3, 8),
                o -> o != y && o.isAlive() && o.family().adult()
                        && (Bonds.parentOf(o, y) || o.family().caresFor(y))
                        && o.status().reactions().threat().hiding()).isEmpty();
    }
    /** Reaching a keeper or a home only stays safe while the threat is not standing at that refuge and the home is not evacuated. */
    private boolean safeAt(Fix threat) {
        LivingEntity owner = y.pet().owner() == null ? null : y.level().getPlayerByUUID(y.pet().owner());
        if (owner == null && y.pet().owner() != null && y.level() instanceof ServerLevel sl
                && sl.getEntity(y.pet().owner()) instanceof HumanNpc resident) owner = resident;
        if (owner != null && owner.isAlive() && !owner.isSpectator() && y.distanceToSqr(owner) <= 6.25
                && owner.position().distanceToSqr(threat.at()) > 36 && SocialDisposition.ownerDread(y, owner.getUUID()) < OwnerFear.REFUGE_DREAD) return true;
        if (y.danger().homeEvacuated()) return false;
        var home = y.life().homeStand();
        return home != null && y.distanceToSqr(Vec3.atBottomCenterOf(home)) < 2.25
                && home.distSqr(BlockPos.containing(threat.at())) > 25;
    }

    /** Emergency tier: stop what you are doing, watch, back away, hide. */
    public static final class ThreatGoal extends Goal {
        private final YukkuriEntity y;
        private final HookRescueGoal hookRescue;
        public ThreatGoal(YukkuriEntity y, HookRescueGoal hookRescue) {
            this.y = y;
            this.hookRescue = hookRescue;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }
        private ThreatReaction threat() { return y.status().reactions().threat(); }
        @Override public boolean canUse() { return threat().wants() && !hookRescue.due(); }
        @Override public boolean canContinueToUse() {
            if (!threat().keeps()) return false;
            if (!hookRescue.due()) return true;
            threat().end(0);
            return false;
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() { threat().start(); }
        @Override public void tick() { threat().tick(); }
        @Override public void stop() { if (threat().stage != ThreatReaction.Stage.NONE) threat().end(60); }
    }
}
