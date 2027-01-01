package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcs;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyFeedingContact;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.pet.rules.VigilOffers;
import io.github.longshou.mcyukkuri.settlement.CommonStore;
import io.github.longshou.mcyukkuri.settlement.ForagePileBlockEntity;
import io.github.longshou.mcyukkuri.settlement.FoundShelter;
import io.github.longshou.mcyukkuri.settlement.PileContact;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.Comparator;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.perception.Senses;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** One response owner for voluntary help beyond the care of the family's young. Food transfers through mouth occupancy. */
public final class Kindness {
    private static final int CUE = 20, RECEIVER_REST = 2400, GIVER_REST = 1200, ATTEMPT = 1200, BLOCKED_LIMIT = 40;
    private enum Act { BITE, COMPANY, ADOPT, RECEIVE }
    public record ShelterOffer(ShelterBlockEntity carton, YukkuriEntity local, boolean ready) {}
    public enum ShelterReply { FOLLOW, STAY, INTERRUPTED }
    private final YukkuriEntity giver;
    private final PileContact pileContact;
    private YukkuriEntity guest;
    private Act act, committedAct;
    private ForagePileBlockEntity pile;
    private Vec3 companyAt;
    private ShelterBlockEntity carton;
    private Vec3 gestureStand;
    private int lookBackAt, gestureDeadline;
    private int ticks, contact, blockedTicks, cooldown, received, nextScan, visited;
    private UUID mealDonor;
    private boolean running, finished, handed, refused, mealSwallowed, blocked;

    public Kindness(YukkuriEntity giver) {
        this.giver = giver;
        pileContact = new PileContact(giver);
    }

    private ServerLevel level() { return (ServerLevel) giver.level(); }
    private YukkuriWorldData relations() { return YukkuriWorldData.get(level()); }
    private static Kindness of(YukkuriEntity entity) { return entity.kindness(); }

    void clock() {
        if (giver.life().isSleeping()) {
            if (act != null && !running) stop();
            return;
        }
        if (cooldown > 0) cooldown--;
        if (nextScan > 0) nextScan--;
        if (visited > 0) visited--;
        if (received > 0 && --received == 0) mealDonor = null;
        if (act != null && !running && (++ticks >= CUE || !valid())) stop();
        if (act == null && giver.component(YukkuriComponents.MOUTH).purpose() == Purpose.KINDNESS
                && !BadgeArcs.holdsBeggingFood(giver)
                && !giver.status().reactions().threat().responding()
                && !giver.isPassenger() && !giver.isRemoved() && nextScan == 0) {
            nextScan = 40;
            // This serving already reached a social contact. Resume chewing without opening it to another request.
            if (!giver.life().finishCarriedMeal(null))
                giver.component(YukkuriComponents.MOUTH).releaseItems(Purpose.KINDNESS, 20);
        }
    }

    private static boolean encountering(YukkuriEntity body) {
        return body.getNavigation() instanceof YukkuriGroundNavigation g && g.encountering();
    }

    private static boolean available(YukkuriEntity body, boolean allowEncounter) {
        var identity = body.status().identity();
        var s = Participation.snapshot(body);
        return Participation.allowsPartner(s, Participation.Kind.COMFORT, true, false)
                && body.hurtTime == 0 && !body.profile().houseBody()
                && !body.profile().dangerToYukkuri() && !body.settlement().society().slave()
                && (identity.free() || identity == Identity.PET) && !ExamSession.running(body)
                && (allowEncounter || !encountering(body));
    }

    private boolean ready() {
        return ready(false);
    }

    private boolean ready(boolean allowEncounter) {
        var body = giver.body().condition();
        return available(giver, allowEncounter) && Participation.can(giver, Participation.Kind.COMFORT, allowEncounter)
                && (giver.family().adult() || giver.family().subadult())
                && giver.life().nutrition() >= 50 && !giver.life().faltering() && !giver.life().wantsFatigueRest()
                && !giver.life().wokenByPeer() && received <= GIVER_REST
                && body.mold() == 0 && !body.sick()
                && !giver.family().active() && !CareBlockEntity.expecting(giver) && !giver.family().birthDuty()
                && !giver.groupInteraction().defense().active() && !giver.predator().active() && !giver.agitation().hunting();
    }

    private boolean withinPetRange(Vec3 at) {
        if (giver.status().identity() != Identity.PET) return true;
        if (!giver.isWithinRestriction(BlockPos.containing(at))) return false;
        var home = giver.life().homeStand();
        if (home != null && at.distanceToSqr(Vec3.atBottomCenterOf(home)) > TravelRange.LEISURE_RADIUS * TravelRange.LEISURE_RADIUS)
            return false;
        var lead = giver.getLeashHolder();
        return !giver.isLeashed() || lead != null && lead.distanceToSqr(at) <= 6 * 6;
    }

    private boolean peer(YukkuriEntity target) {
        return peer(target, false);
    }

    private boolean peer(YukkuriEntity target, boolean allowEncounter) { return peerFault(target, allowEncounter) == null; }

    /** The first reason {@code target} is not a fit peer for this giver, or null when it is (also what the response-ended log prints). */
    private String peerFault(YukkuriEntity target, boolean allowEncounter) {
        if (target == giver || target.level() != giver.level() || !target.isAlive() || target.isPassenger()) return "gone_or_carried";
        if (!withinPetRange(target.position())) return "range";
        // Family care feeds the young this giver looks after (FamilyFeeding), and its own child stays a family matter even while it
        // refuses that care (mould, driven out). Any other relative, young or grown, goes hungry like anyone else.
        if (giver.family().caresFor(target) || ownYoung(target)) return "own_young";
        if (target.family().isActiveFoster(giver) || giver.family().isActiveFoster(target)) return "active_foster";
        // Within a touch the ray is not what matters: a young sitting on a nest rim hides behind its own bed block from a giver beside it.
        if (giver.distanceToSqr(target) > 4 && !giver.hasLineOfSight(target)) return "no_line";
        if (!allowEncounter && !Senses.sees(giver, target)) return "unseen";
        if (target.fighting() || target.groupInteraction().active() || target.groupInteraction().defense().active()) return "busy";
        UUID owner = giver.pet().owner();
        boolean fit = giver.status().identity() == Identity.PET
                ? owner != null && owner.equals(target.pet().owner()) : target.status().identity().free();
        return fit ? null : "identity";
    }

    private boolean ownYoung(YukkuriEntity target) {
        return !target.family().adult() && Bonds.careKin(giver, target)
                && FamilyData.get(level()).children(giver.getUUID()).contains(target.getUUID());
    }

    private boolean lonely(YukkuriEntity target) {
        return target.pet().waitingAfterAbandonment() || target.life().custody().lost()
                || target.family().orphaned() && target.hasReaction() && target.mind().unease() > 20;
    }

    /** A roaming band member whose camp lies beyond the band's own 12-block closeness: the march comes before pairing up. */
    private static boolean bandMarching(YukkuriEntity body) {
        var group = body.settlement().group();
        return group != null && group.kind == SettlementData.Kind.BANDITS
                && body.distanceToSqr(Vec3.atBottomCenterOf(group.center)) > 12 * 12;
    }

    /** Lonely, or a faltering (tired or overheated) one this giver knows and does not dislike, not visited within the receiver rest.
     *  Relatives stroll near a weak one instead (RoamingGoal). */
    private boolean needsCompany(YukkuriEntity target) {
        return !Bonds.careKin(giver, target) && (lonely(target) || target.life().faltering() && giver.life().canRecognize(target)
                && relations().affinity(giver.getUUID(), target.getUUID()) >= BondLevels.AFFINITY_NEUTRAL);
    }

    /** While chewing the donor's own handed bite, low pre-swallow nutrition must not reject that donor's company. */
    private boolean busyWithUrgentNeed(YukkuriEntity visitor) {
        return giver.life().hasUrgentNeed()
                && !(giver.life().mealTicks() > 0 && visitor.getUUID().equals(mealDonor)
                        && !giver.family().stemFoodUrgent() && !giver.life().hasUrgentNonFoodNeed());
    }

    private boolean hungry(YukkuriEntity target) {
        float cutoff = target.malnourished() ? 45f : 30f;
        return target.life().nutrition() < cutoff && of(target).received == 0 && target.life().mealTicks() == 0
                && target.life().canReceiveCareFood();
    }

    /** The guest makes its own refusal. Only the actual invitation can elicit it. */
    private boolean accepts(YukkuriEntity visitor, Act request) {
        if (!available(giver, true) || relations().fear(giver.getUUID(), visitor.getUUID()) >= (request == Act.ADOPT ? 30 : 25))
            return false;
        return switch (request) {
            case COMPANY -> visited == 0 && !bandMarching(giver) && !busyWithUrgentNeed(visitor) && !giver.family().active();
            case ADOPT -> prefersFoster(visitor);
            case BITE -> hungry(giver);
            case RECEIVE -> false;
        };
    }

    /** Clear the offer cooldown once a {@code torn_look} weighing finishes in favor of helping. */
    void allowAfterWeigh() { cooldown = 0; }

    private boolean offerTo(YukkuriEntity target, Act request) {
        if (target.family().orphaned() && (request == Act.ADOPT || request == Act.BITE || request == Act.COMPANY)) {
            if (target.component(YukkuriComponents.ORPHAN).refusedBy(giver)) return false;
            if (!giver.component(YukkuriComponents.ORPHAN).consumeWeighDecision(target.getUUID())) {
                var answer = OrphanLife.weighAdult(giver, target);
                switch (answer) {
                    case WEIGH -> {
                        cooldown = GIVER_REST / 4;
                        giver.component(YukkuriComponents.ORPHAN).requestWeigh(target);
                        GameplayLog.event(giver, "kindness", "response=WEIGH act={} peer={}", request, target.getUUID());
                        return false;
                    }
                    case IGNORE -> {
                        cooldown = GIVER_REST;
                        giver.component(YukkuriComponents.ORPHAN).ignoreOrphan(target);
                        GameplayLog.event(giver, "kindness", "response=IGNORE act={} peer={}", request, target.getUUID());
                        return false;
                    }
                    case REFUSE_MILD, REFUSE_HARD -> {
                        cooldown = GIVER_REST;
                        giver.component(YukkuriComponents.ORPHAN).refuseOrphan(target, answer == OrphanBalance.AdultAnswer.REFUSE_HARD);
                        GameplayLog.event(giver, "kindness", "response=REFUSE_{} act={} peer={}",
                                answer == OrphanBalance.AdultAnswer.REFUSE_HARD ? "HARD" : "MILD", request, target.getUUID());
                        return false;
                    }
                    case GO_STRAIGHT -> {}
                }
            }
        } else if (giver.getRandom().nextDouble() >= giver.life().personality().temperament().willingToGive()) {
            cooldown = GIVER_REST;
            GameplayLog.event(giver, "kindness", "response=IGNORE act={} peer={}", request, target.getUUID());
            return false;
        }
        guest = target;
        act = request;
        return true;
    }

    /** An unshared ordinary mouthful can be offered in place before the first chew completes. */
    public void offerMeal() {
        offerMeal(target -> true, () -> true);
    }

    /** A local can present its bite before the hungry waiter asks. A close hungry relative keeps priority. */
    public boolean offerMealToWaiter(BooleanSupplier kinClear) {
        return giver.status().identity() == Identity.STRAY
                && offerMeal(target -> target.status().identity() == Identity.STRAY && target.pet().waitingAfterAbandonment(), kinClear);
    }

    private boolean offerMeal(Predicate<YukkuriEntity> audience, BooleanSupplier kinClear) {
        if (act != null || cooldown > 0 || !ready() || giver.status().identity() == Identity.WILD_SETTLEMENT) return false;
        var recipient = level().getEntitiesOfClass(YukkuriEntity.class, giver.getBoundingBox().inflate(1.2),
                target -> audience.test(target) && peer(target) && hungry(target)
                        && giver.distanceToSqr(target) <= 1.5 * 1.5)
                .stream().min(Comparator.<YukkuriEntity>comparingInt(target -> target.malnourished() ? 0 : 1)
                        .thenComparingDouble(giver::distanceToSqr)).orElse(null);
        if (recipient == null || !kinClear.getAsBoolean() || !offerTo(recipient, Act.BITE)) return false;
        if (giver.life().prepareKindnessFood()) return true;
        stop();
        return false;
    }

    private ForagePileBlockEntity source(YukkuriEntity target) {
        if (giver.status().identity() == Identity.WILD_SETTLEMENT)
            return CommonStore.nearest(level(), giver.settlement().group(), giver.blockPosition(),
                    candidate -> hasFood(candidate, target));
        var shelter = giver.habitat().shelter();
        var candidate = shelter == null || giver.status().identity() == Identity.STRAY ? null : shelter.pile();
        return candidate != null && hasFood(candidate, target) ? candidate : null;
    }

    private boolean hasFood(ForagePileBlockEntity candidate, YukkuriEntity target) {
        return !candidate.isRemoved() && level().hasChunkAt(candidate.getBlockPos())
                && level().getBlockEntity(candidate.getBlockPos()) == candidate && withinPetRange(candidate.standPoint(giver))
                && !candidate.peek(item -> suitable(target, item)).isEmpty();
    }

    private static boolean suitable(YukkuriEntity target, ItemStack item) {
        return YukkuriLife.kindnessFood(item) && target.life().acceptsFood(item);
    }

    private Desire offer(Act kind, YukkuriEntity peer) {
        return offer(kind, kind, peer);
    }

    private Desire offer(Act keyKind, Act kind, YukkuriEntity peer) {
        double care = giver.life().personality().temperament().willingToGive();
        // Charity toward non-dependents stays strictly below parental feeding (68), home watch (72), absence (78), search (80), first meal (88).
        double pressure = switch (kind) {
            case BITE -> 48 + 18 * care;
            case ADOPT -> 44 + 18 * care;
            case COMPANY -> 38 + 18 * care + .1 * giver.life().personality().attachment();
            case RECEIVE -> 56 + .2 * giver.life().personality().attachment();
        };
        return Desire.offer("kindness", keyKind.name().toLowerCase(java.util.Locale.ROOT), peer.getUUID(),
                // A hungry one that sees a bite brought to it, or a young that is being taken in, drops its practice or its way
                // home and waits for the meeting.
                pressure, giver.distanceTo(peer), kind == Act.RECEIVE && of(peer).act != Act.COMPANY ? Tier.URGENT : Tier.ORDINARY,
                () -> List.of(giver.blockPosition(), peer.blockPosition(), giver.getBbWidth(), peer.getBbWidth()),
                () -> "care=" + care);
    }

    public List<Desire> offers() {
        if (active()) return valid() ? List.of(offer(committedAct != null ? committedAct : act, act, guest)) : List.of();
        if (!available(giver, false)) return List.of();
        var options = new ArrayList<Desire>();
        boolean helping = cooldown == 0 && giver.life().mealTicks() == 0 && ready();
        for (var target : level().getEntitiesOfClass(YukkuriEntity.class, giver.getBoundingBox().inflate(8), p -> p != giver)) {
            if (invitedBy(target) && Senses.sees(giver, target) && accepts(target, of(target).act))
                options.add(offer(Act.RECEIVE, target));
            // Chewing is visible. Wait for the bite to finish before asking the child about adoption.
            if (!helping || !peer(target) || target.life().mealTicks() > 0) continue;
            if (!target.family().orphaned() && giver.life().personality().temperament().willingToGive() <= 0) continue;
            if (target.family().orphaned() && target.component(YukkuriComponents.ORPHAN).refusedBy(giver)) continue;
            if (helpedByOther(target)) continue;
            if (giver.family().canAdopt(target) && (!hungry(target) || source(target) == null)) options.add(offer(Act.ADOPT, target));
            if (hungry(target) && giver.component(YukkuriComponents.MOUTH).freeForExternalWork() && source(target) != null)
                options.add(offer(Act.BITE, target));
            if (needsCompany(target) && !bandMarching(giver)) options.add(offer(Act.COMPANY, target));
        }
        return options;
    }

    /** True when another visible giver already has an active kindness errand toward {@code target}. */
    private boolean helpedByOther(YukkuriEntity target) {
        return !level().getEntitiesOfClass(YukkuriEntity.class, target.getBoundingBox().inflate(12), other ->
                other != giver && other != target && other.isAlive()
                        && of(other).active() && of(other).act != Act.RECEIVE && of(other).guest == target).isEmpty();
    }

    private boolean invitedBy(YukkuriEntity visitor) {
        var invitation = of(visitor);
        // The way to the store is not for the guest to see: a bite is on offer from the moment it is in her mouth.
        return invitation.act != null && invitation.act != Act.RECEIVE && invitation.pile == null && invitation.guest == giver
                && invitation.running && !invitation.finished
                && invitation.carton == null && visitor.isAlive() && giver.hasLineOfSight(visitor);
    }

    public boolean begin(Desire chosen) {
        if (act == null) {
            if (!(level().getEntity((UUID) chosen.target()) instanceof YukkuriEntity target)) return false;
            var request = Act.valueOf(chosen.intentId().toUpperCase(java.util.Locale.ROOT));
            if (request == Act.RECEIVE) {
                act = request;
                guest = target;
            } else {
                if (!offerTo(target, request)) return false;
                if (act == Act.BITE) pile = source(guest);
                else guest.drive().urgent();
            }
        }
        committedAct = act;
        running = true;
        ticks = 0;
        giver.getLookControl().setLookAt(guest, 30, 30);
        if (act == Act.BITE) Performances.play(giver, "joy.helped_glad", Facts.of(""));
        GameplayLog.event(giver, "kindness", "offer act={} peer={}", act, guest.getUUID());
        return true;
    }

    private boolean prefersFoster(YukkuriEntity candidate) {
        if (!mealSwallowed || mealDonor == null || giver.life().mealTicks() != 0
                || relations().affinity(giver.getUUID(), candidate.getUUID()) <= 0)
            return false;
        boolean continuing = of(candidate).running && of(candidate).helping(giver);
        var best = level().getEntitiesOfClass(YukkuriEntity.class, giver.getBoundingBox().inflate(8), other ->
                of(other).ready(continuing && other == candidate) && of(other).peer(giver, continuing && other == candidate)
                        && other.family().canAdopt(giver)
                        && other.life().personality().temperament().is(Gate.WARM)
                        && (other == candidate || of(other).cooldown == 0)
                        && relations().fear(giver.getUUID(), other.getUUID()) < 30
                        && (mealDonor.equals(other.getUUID()) || relations().affinity(giver.getUUID(), other.getUUID()) >= 3))
                .stream().max(Comparator.<YukkuriEntity>comparingInt(other -> relations().affinity(giver.getUUID(), other.getUUID()))
                        .thenComparingDouble(other -> -giver.distanceToSqr(other))).orElse(null);
        return best == candidate;
    }

    private boolean valid() {
        if (act == Act.RECEIVE) return invitedBy(guest) && accepts(guest, of(guest).act);
        // Stay out of active lane-pass encounters before starting, but let an already-running visit pass through a doorway encounter.
        if (act == null || !ready(running) || !peer(guest, running) || giver.distanceToSqr(guest) > 12 * 12) return false;
        if (giver.life().mealTicks() > 0) return false;
        return switch (act) {
            case BITE -> fed() || hungry(guest) && (pile != null || giver.component(YukkuriComponents.MOUTH).purpose() == Purpose.KINDNESS);
            case COMPANY -> needsCompany(guest) && !bandMarching(giver)
                    && (companyAt == null || guest.distanceToSqr(companyAt) <= 2.25);
            case ADOPT -> giver.family().canAdopt(guest);
            case RECEIVE -> false;
        };
    }

    public boolean continues() {
        if (running && !finished && ticks < ATTEMPT && valid()) return true;
        if (running && act != null && guest != null)
            GameplayLog.limited(giver, "kindness", "end." + act, 200, "response ended act={} peer={} finished={} ticks={} ready={} peerFault={} near={}",
                    act, guest.getUUID(), finished, ticks, ready(true), peerFault(guest, true), giver.distanceToSqr(guest));
        return false;
    }
    /** A response is under way from the accepted request until it stops; ambient wild cards must not reserve her then. */
    public boolean active() { return act != null; }
    public boolean helping(YukkuriEntity peer) { return act != null && guest == peer; }
    public Commitment commitment() { return act == Act.BITE && contact > 0 && !fed() ? Commitment.HARD : Commitment.NONE; }
    /** Her bite is in the guest's mouth: she stays and looks on until it is chewed, and only then turns to the next thing. */
    private boolean fed() { return act == Act.BITE && giver.getUUID().equals(of(guest).mealDonor); }

    public Step advance() {
        if (!continues()) return Step.DONE;
        step();
        return blocked ? Step.FAILED : finished ? Step.DONE : Step.RUNNING;
    }

    private void faceGuest() {
        giver.getLookControl().setLookAt(guest, 30, 30);
        SurfaceApproach.face(giver, SurfaceApproach.yaw(giver.position(), guest.position()));
    }

    private void step() {
        ticks++;
        if (act == Act.RECEIVE) {
            SurfaceApproach.halt(giver);
            faceGuest();
            return;
        }
        if (fed()) {
            SurfaceApproach.halt(giver);
            faceGuest();
            finished = guest.life().mealTicks() == 0;
            return;
        }
        if (carton != null) { gesture(); return; }
        if (pile != null) {
            if (!hasFood(pile, guest) || !giver.component(YukkuriComponents.MOUTH).freeForExternalWork()) { refused = true; finished = true; return; }
            if (pileContact.tick(pile)) {
                var food = pile.take(item -> suitable(guest, item));
                if (!food.isEmpty()) {
                    giver.component(YukkuriComponents.MOUTH).set(Purpose.KINDNESS, food);
                    guest.drive().urgent();
                } else { refused = true; finished = true; }
                pile = null;
            }
            return;
        }
        if (!FamilyFeedingContact.mouthsMeet(giver, guest)) {
            if (act == Act.COMPANY && contact >= CUE) { finished = true; return; }
            if (contact > 0 && act == Act.BITE) Performances.play(giver, "joy.helped_glad", Facts.of(""));
            contact = 0;
            // Resolve a live stand against the guest's current box so a small guest step never turns a cached stand into an overlap,
            // and tolerate a brief refusal while the guest is still moving or the route cache holds its retry interval.
            var spot = FamilyFeedingContact.approachSpot(giver, guest);
            var walking = spot == null || !withinPetRange(spot) ? SurfaceApproach.Result.BLOCKED
                    : SurfaceApproach.walkResult(giver, spot, guest, .85);
            if (walking == SurfaceApproach.Result.BLOCKED) {
                SurfaceApproach.halt(giver);
                if (!encountering(giver) && ++blockedTicks >= BLOCKED_LIMIT) {
                    GameplayLog.event(giver, "kindness", "approach blocked act={} peer={} stand={}", act, guest.getUUID(), spot);
                    blocked = true;
                }
            } else if (walking == SurfaceApproach.Result.ARRIVED) {
                blockedTicks = 0;
                faceGuest();
                if (act == Act.COMPANY) {
                    if (!of(guest).accepts(giver, act)) decline();
                } else if (of(guest).accepts(giver, act)) FamilyFeedingContact.faceEachOther(giver, guest);
                else decline();
            } else {
                blockedTicks = 0;
            }
            return;
        }
        SurfaceApproach.halt(giver);
        faceGuest();
        var receiver = of(guest);
        if (act == Act.COMPANY) {
            if (receiver.act == Act.RECEIVE && receiver.guest != giver) { decline(); return; }
            if (receiver.act != Act.RECEIVE || receiver.guest != giver) {
                if (!receiver.accepts(giver, act) || contact > 0) decline();
                return;
            }
        } else if (!receiver.accepts(giver, act)) { decline(); return; }
        var clip = ClipMarkers.of(YukkuriAction.OFFER_BITE.id());
        if (contact++ == 0 && act == Act.BITE)
            Performances.play(giver, "joy.kindness_received", Facts.of(""));
        if (act == Act.BITE && giver.reactionAction() == YukkuriAction.OFFER_BITE)
            guest.forage().pauseForBite(giver.component(YukkuriComponents.MOUTH).stack(Purpose.KINDNESS));
        int cue = act == Act.BITE ? clip.ticks("contact", clip.length() / 2) : CUE;
        if (contact < cue) return;
        switch (act) {
            case BITE -> give();
            case COMPANY -> {
                if (contact == CUE) {
                    companyAt = guest.position();
                    relations().interact(giver.getUUID(), guest.getUUID(), 1, 0);
                    guest.mind().add(-3, "kindness_company");
                    GameplayLog.event(giver, "kindness", "kept company peer={}", guest.getUUID());
                    // Only sustained contact earns the helper's smile. Leave a live response to the guest or danger alone.
                    if (!giver.hasReaction() && !giver.status().reactions().threat().responding())
                        Performances.play(giver, "joy.helped_glad", Facts.of(""));
                    startShelterGesture();
                }
                finished = contact >= CUE + 600;
            }
            case ADOPT -> {
                giver.social().noteContact(guest);
                if (giver.family().adopt(guest)) {
                    giver.social().startGreeting(guest, "foster");
                    guest.component(YukkuriComponents.ORPHAN).noteAdopted(giver);
                }
                finished = true;
            }
        }
    }

    private void decline() {
        GameplayLog.event(guest, "kindness", "response=REFUSE act={} peer={}", act, giver.getUUID());
        refused = true;
        finished = true;
    }

    private boolean shelterVisit() {
        return guest.pet().waitingAfterAbandonment() && FoundShelter.invitationTraveler(guest)
                && FoundShelter.invitationTraveler(giver) && FoundShelter.canTakeFoundShelter(guest);
    }

    private void startShelterGesture() {
        if (!shelterVisit()) return;
        var receiver = of(guest);
        var home = FoundShelter.visibleVacantCarton(giver, guest, candidate -> receiver.fresh(candidate, giver));
        if (home == null) return;
        var direction = FoundShelter.invitationOpening(home).subtract(giver.position()).multiply(1, 0, 1);
        // One or two body lengths is enough to show the direction while staying outside the opening.
        var destination = giver.position().add(direction.scale(Math.min(.5, 2 * giver.getBbWidth() / direction.length())));
        gestureStand = SurfaceApproach.stand(giver, destination);
        if (gestureStand != null) {
            carton = home;
            gestureDeadline = ticks + ClipMarkers.of(YukkuriAction.LOOK_AROUND.id()).length();
        }
    }

    private void gesture() {
        if (ticks >= gestureDeadline || !FoundShelter.invitationTraveler(giver) || !FoundShelter.invitationTraveler(guest)
                || !FoundShelter.visibleInvitation(giver, guest, carton)) { finished = true; return; }
        if (gestureStand != null) {
            // The glance only needs a visible step in the right direction, without lining up a contact pose.
            double closeEnough = giver.getBbWidth() / 4;
            if (giver.distanceToSqr(gestureStand) > closeEnough * closeEnough) {
                var step = SurfaceApproach.walkResult(giver, gestureStand, guest, .85);
                if (step == SurfaceApproach.Result.BLOCKED) finished = true;
                if (step != SurfaceApproach.Result.ARRIVED) return;
            }
            SurfaceApproach.halt(giver);
            gestureStand = null;
        }
        float yaw = SurfaceApproach.yaw(giver.position(), guest.position());
        SurfaceApproach.face(giver, yaw);
        if (lookBackAt == 0 && Math.abs(Mth.wrapDegrees(giver.getYRot() - yaw)) < 2) {
            if (!Performances.play(giver, "joy.carton_look_back", Facts.of(""))) { finished = true; return; }
            lookBackAt = ticks;
            gestureDeadline = ticks + ClipMarkers.of(YukkuriAction.LOOK_AROUND.id()).length();
            GameplayLog.event(giver, "kindness", "carton offered peer={} shelter={} clip={}",
                    guest.getUUID(), carton.getBlockPos(), YukkuriAction.LOOK_AROUND.id());
        }
    }

    /** The receiver samples a live company gesture while choosing its own next life task. */
    public ShelterOffer liveShelterOffer() {
        if (!giver.pet().waitingAfterAbandonment() || giver.life().nutrition() < 30 || giver.life().mealTicks() != 0
                || !giver.component(YukkuriComponents.MOUTH).freeForExternalWork()) return null;
        var locals = level().getEntitiesOfClass(YukkuriEntity.class, giver.getBoundingBox().inflate(8), local -> {
            var visit = of(local);
            return visit.guest == giver && !visit.finished && visit.carton != null && visit.ticks < visit.gestureDeadline
                    && giver.hasLineOfSight(local) && FoundShelter.visibleInvitation(local, giver, visit.carton)
                    && (visit.lookBackAt == 0 || local.reactionAction() == YukkuriAction.LOOK_AROUND)
                    && visit.valid() && visit.shelterVisit() && fresh(visit.carton, local);
        });
        var local = locals.stream().min(Comparator.comparingDouble(giver::distanceToSqr)).orElse(null);
        return local == null ? null : new ShelterOffer(of(local).carton, local, of(local).lookBackAt > 0);
    }

    public ShelterReply answerShelter(ShelterOffer offer) {
        of(offer.local()).finished = true;
        var home = offer.carton();
        var evidence = evidence(offer.local());
        // Attachment shifts the age at which cover wins from the first to the last third of the vigil.
        double age = giver.pet().vigilProgress();
        double wait = (1 + giver.life().personality().temperament().attached()) / 3;
        boolean willing = age + evidence.need() + evidence.bond() >= wait;
        var look = Vec3.atCenterOf(giver.pet().abandonmentSite());
        giver.getLookControl().setLookAt(look.x, look.y, look.z);
        var action = willing ? YukkuriAction.LOOK_AROUND : YukkuriAction.DROOP;
        if (!Performances.play(giver, "sad.shelter_decision", Facts.of("").band(willing ? "willing" : "stay")))
            return ShelterReply.INTERRUPTED;
        giver.pet().vigilOffers().answer(site(home), evidence);
        GameplayLog.event(giver, "kindness", "carton decision={} local={} shelter={} clip={}",
                willing ? "follow" : "stay", offer.local().getUUID(), home.getBlockPos(), action.id());
        return willing ? ShelterReply.FOLLOW : ShelterReply.STAY;
    }

    private VigilOffers.Evidence evidence(YukkuriEntity local) {
        var life = giver.life();
        // Fatigue rises from the leisure band to urgent rest. Wetness rises through the ordinary cover band.
        double fatigue = Math.clamp((60 - life.energy()) / 35, 0, 1);
        double need = .45 * Math.max(Math.max(fatigue, life.wetness() / 50), life.temperature().cold() ? 1 : 0);
        double bond = Math.clamp(relations().affinity(giver.getUUID(), local.getUUID()) / 40.0, 0, .25);
        return new VigilOffers.Evidence(need, bond);
    }

    private VigilOffers.Site site(ShelterBlockEntity carton) {
        return new VigilOffers.Site(level().dimension().location().toString(), carton.getBlockPos().asLong());
    }

    private boolean fresh(ShelterBlockEntity carton, YukkuriEntity local) {
        return giver.pet().vigilOffers().fresh(site(carton), evidence(local));
    }

    private void give() {
        boolean handed = giver.component(YukkuriComponents.MOUTH)
                .offerKindnessFood(item -> guest.life().beginKindnessMeal(giver, item));
        if (handed) {
            this.handed = true;
            giver.life().personality().experienced(Trait.FRIENDLINESS, 1, "shared_food");
            var receiver = of(guest);
            receiver.received = RECEIVER_REST;
            receiver.mealDonor = giver.getUUID();
            receiver.mealSwallowed = false;
            if (giver.family().canAdopt(guest)) giver.social().noteContact(guest);
            if (guest.family().orphaned()) guest.component(YukkuriComponents.ORPHAN).noteKindness(giver);
            GameplayLog.event(giver, "kindness", "bite handed peer={} clip={}", guest.getUUID(), giver.getAnimationId());
            if (shelterVisit()) {
                act = Act.COMPANY;
                contact = 0;
            }
        } else {
            cooldown = GIVER_REST;
            finished = true;
        }
    }

    public void swallowed(UUID donor) {
        if (donor != null && donor.equals(mealDonor)) mealSwallowed = true;
    }

    public void stop() {
        if (act == null) return;
        boolean served = act == Act.BITE && (handed || fed()) && !refused;
        if (act == Act.BITE && !served && giver.reactionAction() == YukkuriAction.OFFER_BITE) giver.cancelReaction();
        if (act != Act.RECEIVE)
            cooldown = Math.max(cooldown, act == Act.COMPANY && companyAt != null ? RECEIVER_REST
                    : served ? CUE : GIVER_REST);
        // A guest who was really kept company rests from every visitor, so a body that stays weak is not visited in a loop.
        if (act == Act.COMPANY && companyAt != null) of(guest).visited = RECEIVER_REST;
        if (running) SurfaceApproach.halt(giver);
        running = finished = handed = refused = false;
        guest = null; pile = null; act = committedAct = null; companyAt = null;
        carton = null; gestureStand = null; lookBackAt = gestureDeadline = 0;
        ticks = contact = blockedTicks = 0;
        blocked = false;
        pileContact.reset();
    }
}
