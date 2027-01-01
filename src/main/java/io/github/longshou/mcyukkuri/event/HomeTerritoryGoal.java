package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.entity.Behaviors;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.EcologyMovement;

import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.RamPerson;
import io.github.longshou.mcyukkuri.motor.geom.RamContact;
import io.github.longshou.mcyukkuri.perception.DangerMath;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.DenBarrier;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.YukkuriSocial;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One encounter at a real home. The same visitor gets one warning and one escalation per visit. */
public final class HomeTerritoryGoal extends DriveGoal implements MotorOwner {
    private static final double RADIUS = 3;
    // Allow a visible turn before warning; allow a full puff before escalating.
    private static final int LOOK = 12;
    private static final int PUFF = ClipMarkers.of("puff").length();
    // A yield walk round the nest rim happens at waddle pace, so it needs more than one puff.
    private static final int NEST_VISIT = LOOK + 4 * PUFF;
    private static final int VISIT = LOOK + 2 * PUFF + ClipMarkers.of(RamContact.CLIP).length();
    private final YukkuriEntity body;
    private record Home(BlockPos site, BlockPos mouth, BlockPos refuge, boolean sealed, boolean softNest) {}
    private Home home;
    private LivingEntity intruder;
    /** Harm done at the keeper's own home. */
    private record Offence(BlockPos site, LivingEntity actor) {}
    private record Seen(Home home, LivingEntity intruder, boolean nest) {}
    private Offence offence;
    private Seen seen;
    /** Food taken from a heap it keeps: this stand comes before anybody at its door, and {@code pileMode} is the stand having the body. */
    private PileStand stand;
    private HomeGuard guard;
    private boolean pileMode, guardMode, chaseLogged, chaseWarned;
    private BlockPos learnedBowl, seenBowl;
    private UUID welcomedPeer;
    private YukkuriEntity child;
    private RamPerson ram;
    private boolean nestVisit;
    private Vec3 aside;
    private int elapsed;
    private boolean active, yielded;
    private long scanAt;
    private final GoTo.Travel chaseWalk = new GoTo.Travel(), refugeTravel = new GoTo.Travel();

    public HomeTerritoryGoal(YukkuriEntity body) {
        super(body);
        this.body = body;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public String ownerId() { return Behaviors.HOME_TERRITORY; }
    @Override public boolean active() { return active; }
    public String activity() { return Behaviors.HOME_TERRITORY; }

    private Home home() {
        var claim = HomeClaim.of(body);
        if (claim != null) {
            if (!claim.declared || claim.stage == HomeClaimData.Stage.RETREAT) return null;
            return new Home(claim.site.pos(), claim.site.pos(), claim.site.pos(), false, false);
        }
        var bed = body.life().homeStand();
        if (bed == null) return null;
        var den = body.habitat().shelter();
        // A roof an owned one merely stands under is cover, not a home: others may shelter there too. A wild one has no other
        // roof for an address than the house its family declared its own.
        if (den == null && body.life().naturalHome() && !body.habitat().wildLiver()) return null;
        boolean soft = body.level().getBlockEntity(bed) instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.NEST;
        return den == null ? new Home(bed, bed, bed, false, soft)
                : new Home(den.getBlockPos(), den.entrance(), bed, DenBarrier.sealed(den), false);
    }

    /** {@code pile}: for the stand at a heap, which a swimming kind makes as well. */
    private boolean available(boolean pile) {
        var identity=body.status().identity();
        var threat = body.status().reactions().threat();
        return body.isAlive() && !body.inert() && !body.isPassenger() && !body.isPanicking() && !threat.holdingStance()
                && (pile || !threat.hiding() && threat.stage() != ThreatReaction.Stage.RETREAT)
                && (pile || !body.life().isSleeping() && !body.life().dazed())
                && !body.profile().houseBody() && (!body.profile().aquatic() || pile) && !body.profile().dangerToYukkuri()
                && !body.settlement().society().slave() && identity != Identity.STOCK
                && !body.isCommandPlaying() && !body.operations().active() && body.life().mealTicks() == 0
                && !body.isInWaterOrBubble() && !body.isOnFire() && !body.life().hasUrgentNeed();
    }

    private static boolean nearHome(Home at, LivingEntity visitor) {
        return at.mouth.distToCenterSqr(visitor.getX(), visitor.getY(), visitor.getZ()) <= RADIUS * RADIUS
                || at.refuge.distToCenterSqr(visitor.getX(), visitor.getY(), visitor.getZ()) <= RADIUS * RADIUS;
    }

    /** In the home or standing in its way in: whoever is only near it is outside, and no intruder. */
    private static boolean intrudes(Home at, LivingEntity visitor) {
        return on(at.site, visitor) || on(at.mouth, visitor) || on(at.refuge, visitor);
    }

    private static boolean on(BlockPos cell, LivingEntity visitor) {
        double dx = visitor.getX() - cell.getX() - .5, dz = visitor.getZ() - cell.getZ() - .5, reach = .75 + visitor.getBbWidth() / 2;
        return dx * dx + dz * dz <= reach * reach && Math.abs(visitor.getY() - cell.getY()) < 1.5;
    }

    private static boolean inStandReach(Home at, Vec3 pos) {
        double reach = Math.max(RADIUS, DangerMath.HOME_GROUND_RADIUS);
        return new AABB(at.mouth).minmax(new AABB(at.refuge)).inflate(reach).contains(pos);
    }

    private boolean offendingBase(Home at, LivingEntity visitor) {
        return offence != null && offence.actor == visitor && offence.site.equals(at.site)
                && visitor.isAlive() && !visitor.isRemoved() && visitor.level() == body.level()
                && !visitor.isSpectator() && !raiding(at, visitor);
    }

    /** True while this goal is actively standing its ground (not yielding, not a food-pile stand) against {@code actorId}. */
    public boolean standingAgainst(UUID actorId) {
        return active && !pileMode && !yielded && intruder != null && intruder.getUUID().equals(actorId);
    }

    /** True when this goal can and will stand against {@code visitor} now (read-only; shared with ThreatReaction). */
    public boolean canStandNow(LivingEntity visitor) {
        if (visitor == null || visitor == body || body.level().isClientSide
                || visitor instanceof YukkuriEntity
                || !(visitor instanceof Player || visitor instanceof HumanNpc)
                || body.pet().ownedBy(visitor.getUUID())
                || !body.danger().isHostile(visitor.getUUID())
                || !visitor.isAlive() || visitor.isRemoved() || visitor.level() != body.level() || visitor.isSpectator()
                || visitor instanceof Player player && body.life().seeksOfferedFood(player)) return false;
        if (active) return !pileMode && !yielded && intruder == visitor;
        if (body.groupInteraction().active() || guarding() || !available(false) || !body.onGround()) return false;
        var at = home();
        if (at == null || !nearHome(at, body) || raiding(at, visitor)) return false;
        if (offence != null && offence.actor == visitor) {
            if (!offendingBase(at, visitor)) return false;
        } else if (intruder == visitor) {
            return false;
        }
        return inStandReach(at, visitor.position()) && Senses.sees(body, visitor) && body.hasLineOfSight(visitor);
    }

    /** Prompts the next territory scan immediately once threat reaction chooses to stand. */
    public void noticeStand() {
        if (!active) scanAt = body.level().getGameTime();
    }

    /** Lets a kept pet react when it hears a band's pre-arrival sign via shared hearing. */
    public static void heardBanditSign(YukkuriEntity pet, YukkuriEntity source, BlockPos pos, String kind) {
        HomeGuard.heardBanditSign(pet, source, pos, kind);
    }

    private boolean standsAgainst(LivingEntity visitor) {
        return body.status().reactions().threat().standsAtHomeAgainst(visitor);
    }

    private boolean visit(Home at, LivingEntity visitor) {
        return visitor.isAlive() && !visitor.isRemoved() && visitor.level() == body.level()
                && !visitor.isSpectator() && (nearHome(at, visitor) || standsAgainst(visitor)) && !raiding(at, visitor);
    }

    private boolean raiding(Home at, LivingEntity visitor) {
        return body.habitat().witnessedRaid(at.site, visitor.getUUID())
                || visitor instanceof YukkuriEntity peer && body.life().seesRaid(peer, at.site);
    }

    /** A strange young one it bears near it is no visitor to answer for: it may be the very one it feeds or takes in. */
    private boolean toleratedYoung(YukkuriEntity peer) {
        var contact = SocialDisposition.contact(body, peer);
        return contact.fear() < BondLevels.AFFECTION_FEAR_LIMIT && SocialDisposition.toleratesStrangeYoung(body, peer, contact);
    }

    private boolean nestVisitor(Home at, LivingEntity visitor) {
        return at.softNest && body.family().adult() && visitor instanceof YukkuriEntity peer && peer != body
                && visit(at, peer) && !peer.isPassenger() && !peer.profile().dangerToYukkuri() && Recognition.recognizes(body, peer)
                && !FamilyNest.sameNest(body, peer) && !body.family().courting(peer) && body.hasLineOfSight(peer) && !toleratedYoung(peer)
                && !(body.getNavigation() instanceof YukkuriGroundNavigation nav && nav.inEncounterWith(peer))
                && intrudes(at, peer);
    }

    private boolean stranger(Home at, LivingEntity visitor) {
        if (visitor == body || !visit(at, visitor) || !intrudes(at, visitor) && !standsAgainst(visitor) || !body.hasLineOfSight(visitor)) return false;
        if (visitor instanceof YukkuriEntity peer) {
            if (!Senses.sees(body, peer)) return false;
            if (peer.profile().dangerToYukkuri() || peer.isPassenger() || !Recognition.recognizes(body, peer)
                    || Bonds.careOrMate(body, peer) || Bonds.sameGroupId(body, peer)
                    || FamilyNest.sameNest(body, peer) || SocialDisposition.caringContact(body, peer) || body.pet().housemate(peer)
                    || body.family().courting(peer)) return false;
            var den = body.habitat().shelter();
            var claim = HomeClaim.of(body);
            if (den != null && den.owns(peer.getUUID()) || claim != null && claim.members.contains(peer.getUUID())) return false;
            if (toleratedYoung(peer)) return false;
            var contact = SocialDisposition.contact(body, peer);
            return contact.closeness() < BondLevels.TRUST_FAMILIAR || contact.fear() >= BondLevels.AFFECTION_FEAR_LIMIT;
        }
        if (!(visitor instanceof Player || visitor instanceof HumanNpc)
                || !Senses.sees(body, visitor)
                || visitor.getUUID().equals(body.pet().owner())
                || visitor instanceof Player player && body.life().seeksOfferedFood(player)) return false;
        if (body.danger().isHostile(visitor.getUUID())) return true;
        var contact = SocialDisposition.contact(body, visitor);
        return contact.closeness() < BondLevels.TRUST_FAMILIAR || contact.fear() >= BondLevels.AFFECTION_FEAR_LIMIT;
    }

    /**
     * Actual harm or a lift attempt counts even when the resident knows this player, but never from its own owner: a pet shrinks, trembles or
     * pleads at its keeper (the struck stance and the care refusals, by its owner-fear weight) and does not guard its home against it.
     */
    public void offended(Player player) {
        if (body.pet().ownedBy(player.getUUID())) return;
        var at = home();
        if (at == null || !nearHome(at, body) || !visit(at, player)) return;
        GameplayLog.event(body, "home-claim", "territory offended target={} site={} pile=false", player.getUUID(), at.site);
        offence = new Offence(at.site.immutable(), player);
        seen = null;
        scanAt = body.level().getGameTime();
    }

    /**
     * Someone took food from the heap at {@code site}: the keeper stands up for it wherever it is, even without a home of its own.
     * Never against its own owner, and never against a predator (which it flees by the ordinary threat reaction). {@code called}: it
     * learned of it from another keeper's call.
     */
    public void foodTaken(BlockPos site, LivingEntity actor, boolean called) {
        if (body.inert() || body.pet().ownedBy(actor.getUUID()) || actor instanceof YukkuriEntity peer && peer.profile().dangerToYukkuri()) return;
        GameplayLog.event(body, "home-claim", "territory offended target={} site={} pile=true called={}", actor.getUUID(), site, called);
        if (!guarding()) stand = new PileStand(this, body, site, actor, called);
        else if (!called && stand.site().equals(site)) stand.again(actor);
    }

    /** It has a robbed heap on its mind: it is standing up for it, or goes back to it as soon as its body is free. */
    boolean guarding() { return stand != null && !stand.over(); }

    /** The face of the stand it is in, "" for none. */
    public String activityFace() { return pileMode && active ? stand.activityFace() : ""; }

    private boolean offending(Home at, LivingEntity visitor) {
        return offence != null && offence.actor == visitor && offence.site.equals(at.site) && visit(at, visitor);
    }

    private LivingEntity visitor(Home at) {
        double reach = Math.max(RADIUS, DangerMath.HOME_GROUND_RADIUS);
        return body.level().getEntitiesOfClass(LivingEntity.class, new AABB(at.mouth).minmax(new AABB(at.refuge)).inflate(reach),
                visitor -> visitor != intruder
                        && (at.softNest && visitor instanceof YukkuriEntity ? nestVisitor(at, visitor) : stranger(at, visitor)))
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
    }

    /** The stationary declaration yields to a new encounter, which the normal territory goal owns. */
    public boolean declarationChallenged() {
        if (!body.onGround() || body.level().getGameTime() < scanAt) return false;
        if (guarding()) return available(true);
        var at = home();
        return available(false) && at != null && nearHome(at, body) && (offence != null && offending(at, offence.actor) || visitor(at) != null);
    }

    /** Passive clock scan: observes the current intruder; offers only read what was seen here. */
    public void look() {
        if (active || body.level().isClientSide) return;
        long now = body.level().getGameTime();
        if (now < scanAt) return;
        scanAt = now + 10;
        if (body.groupInteraction().active() || !available(false) || !body.onGround()) { seen = null; return; }
        var current = home();
        if (current == null || home == null || !current.site.equals(home.site)) intruder = null;
        if (current == null || !nearHome(current, body)) { offence = null; seen = null; seenBowl = null; return; }
        if (body.pet().isPet() && body.pet().owner() != null) {
            seenBowl = HomeGuard.learnAndReadBowl(body, current.site);
            if (welcomedPeer != null && (!(body.level() instanceof net.minecraft.server.level.ServerLevel server)
                    || !(server.getEntity(welcomedPeer) instanceof YukkuriEntity w)
                    || !HomeGuard.isIntruder(body, current.site, seenBowl, w))) {
                welcomedPeer = null;
            }
            var petIntruder = HomeGuard.findIntruder(body, current.site, seenBowl, welcomedPeer);
            if (petIntruder != null) {
                seen = new Seen(current, petIntruder, false);
                return;
            }
        } else {
            seenBowl = null;
            welcomedPeer = null;
        }
        if (offence != null && !offending(current, offence.actor)) offence = null;
        LivingEntity candidate;
        if (offence != null) candidate = offence.actor;
        else {
            if (intruder != null && visit(current, intruder)) { seen = null; return; }
            candidate = visitor(current);
        }
        if (candidate == null) { seen = null; return; }
        seen = new Seen(current, candidate, nestVisitor(current, candidate));
    }

    @Override protected boolean eligible() {
        return !body.level().isClientSide && (active || !body.groupInteraction().active()) && available(guarding());
    }

    @Override protected List<Desire> wants() {
        if (guarding()) return active || body.onGround() ? List.of(offer("pile", stand.site(), stand.thief(), 95)) : List.of();
        if (active && guardMode) return stillValid() ? List.of(offer("pet_guard", home.site, intruder.getUUID(), 88)) : List.of();
        if (active) return stillValid() ? List.of(offer(nestVisit ? "nest" : "guard", home.site, intruder.getUUID(), 85)) : List.of();
        if (seen == null || !body.onGround() || !seen.intruder.isAlive() || seen.intruder.isRemoved()
                || seen.intruder.level() != body.level()) return List.of();
        boolean petGuard = body.pet().isPet() && body.pet().owner() != null && seen.intruder instanceof YukkuriEntity peer
                && !peer.getUUID().equals(welcomedPeer) && HomeGuard.isIntruder(body, seen.home.site, seenBowl, peer);
        if (petGuard) return List.of(offer("pet_guard", seen.home.site, seen.intruder.getUUID(), 88));
        if (!visit(seen.home, seen.intruder)) return List.of();
        return List.of(offer(seen.nest ? "nest" : "guard", seen.home.site, seen.intruder.getUUID(), 85));
    }

    private Desire offer(String kind, BlockPos site, UUID target, double want) {
        return Desire.offer("territory", kind, target, want, 0, Tier.URGENT,
                () -> List.of(site, target, body.life().isSleeping(), body.blockPosition()),
                () -> kind + " site=" + site + " target=" + target);
    }

    @Override public boolean refusesWhenDeclined() { return true; }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (body.groupInteraction().active() || !available(guarding()) || !body.onGround()) return false;
        if (guarding()) {
            if (body.life().isSleeping()) { body.life().wakeForDanger("pile_theft"); return false; }
            HomeClaim.interruptDeclaration(body);
            active = pileMode = true;
            chaseLogged = chaseWarned = false;
            EcologyMovement.halt(body);
            return true;
        }
        if (seen == null) return false;
        var current = home();
        if (current == null || !current.site.equals(seen.home.site)) { seen = null; return false; }
        if ("pet_guard".equals(offer.desire().intentId()) && seen.intruder instanceof YukkuriEntity peer
                && HomeGuard.isIntruder(body, current.site, seenBowl, peer)) {
            home = current;
            intruder = peer;
            learnedBowl = seenBowl;
            seen = null;
            HomeClaim.interruptDeclaration(body);
            active = true; guardMode = true; elapsed = 0;
            guard = new HomeGuard(body, home.site, home.refuge, learnedBowl, peer, refugeTravel);
            EcologyMovement.halt(body);
            guard.begin();
            return true;
        }
        if (!visit(current, seen.intruder)) { seen = null; return false; }
        home = current;
        intruder = seen.intruder;
        nestVisit = seen.nest;
        seen = null;
        HomeClaim.interruptDeclaration(body);
        active = true; elapsed = 0; yielded = false; chaseLogged = false; chaseWarned = false;
        if (body.danger().isHostile(intruder.getUUID()) && !(intruder instanceof YukkuriEntity))
            body.status().reactions().threat().commitStandDecision(intruder, true);
        child = body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(RADIUS),
                y -> y.isAlive() && body.family().caresFor(y) && Recognition.recognizes(body, y))
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
        EcologyMovement.halt(body);
        return true;
    }

    @Override public boolean stillValid() {
        if (!active || body.groupInteraction().active() || pileMode != guarding() || !available(pileMode)) return false;
        if (pileMode) return true;
        if (guardMode) return guard != null && guard.stillValid();
        var current = home();
        return current != null && current.site.equals(home.site) && visit(home, intruder) && elapsed < (nestVisit ? (aside != null ? NEST_VISIT : LOOK + PUFF + 1) : VISIT)
                && !(intruder instanceof YukkuriEntity peer && (SocialDisposition.caringContact(body, peer) || FamilyNest.sameNest(body, peer)));
    }

    @Override public Commitment commitment() { return active ? Commitment.SOFT : Commitment.NONE; }

    @Override public ExecutorGate.Step advance() {
        if (pileMode) stand.tick();
        else if (guardMode) guard.tick();
        else step();
        return stillValid() ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
    }

    static boolean familiar(SocialDisposition.Contact contact) {
        return contact.closeness() >= BondLevels.TRUST_FAMILIAR && contact.fear() < BondLevels.AFFECTION_FEAR_LIMIT;
    }

    SocialDisposition.Contact contact(LivingEntity other) { return SocialDisposition.contact(body, other); }

    /** Its own nerve before {@code other}: against another yukkuri the difference in size counts too. */
    double courage(LivingEntity other) {
        double nerve = resolve(body, contact(other), other instanceof YukkuriEntity ? body.getBbWidth() / other.getBbWidth() : 1);
        // A fright this very one gave it takes the nerve to stand up to them.
        return body.mind().feeling().fears(other.getUUID()) ? nerve - .5 : nerve;
    }

    boolean yieldsTo(double courage, LivingEntity against) {
        if (against != null && !(against instanceof YukkuriEntity) && body.danger().isHostile(against.getUUID())) {
            return !body.status().reactions().threat().standsAtHomeAgainst(against);
        }
        return TerritoryResponse.yields(body.family().adult(), body.body().weak() || body.body().mold() > 0, body.family().carry().carrying(), courage,
                against instanceof YukkuriEntity peer ? resolve(peer, body) : Double.NaN);
    }

    private void step() {
        if (raiding(home, intruder)) return;
        elapsed++;
        body.getLookControl().setLookAt(intruder, 30, 30);
        if (elapsed < LOOK) {
            SurfaceApproach.face(body,SurfaceApproach.yaw(body.position(),intruder.position()));
            return;
        }
        if (nestVisit) {
            if (elapsed == LOOK) resolveNestVisit();
            else if (HomeClaim.declaring(body)) {
                elapsed = LOOK;
                SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), intruder.position()));
            } else if (elapsed == LOOK + 1 && !yielded && nestVisitor(home, intruder) && intruder.blockPosition().equals(home.site)) {
                puff();
            }
            if (aside != null && body.onGround()) {
                var movement = SurfaceApproach.walkResult(body, aside, intruder, 1);
                if (movement == SurfaceApproach.Result.ARRIVED || movement == SurfaceApproach.Result.BLOCKED) {
                    if (movement == SurfaceApproach.Result.ARRIVED)
                        GameplayLog.event(body, "home-claim", "nest gave space peer={} stand={}", intruder.getUUID(), aside);
                    elapsed = NEST_VISIT;
                }
            }
            return;
        }
        if (ram != null && !stranger(home, intruder) && !offending(home, intruder)) {
            body.motor().cancel(this, "territory_visitor_withdrew");
            return;
        }
        boolean person = !(intruder instanceof YukkuriEntity);
        var contact = contact(intruder);
        double courage = courage(intruder);
        if (intruder instanceof Player player && player.isSprinting() && contact.wariness() >= .8
                && body.distanceToSqr(player) < 4 && courage < .30 && HomeClaim.displaced(body, player)) return;
        if (TerritoryResponse.respond(false, false, yieldsTo(courage, intruder), person) == TerritoryResponse.Response.YIELD) {
            if (!yielded) {
                if (ram != null) body.motor().cancel(this, "territory_yielded");
                yielded = true;
                if (person && body.danger().isHostile(intruder.getUUID()))
                    body.status().reactions().threat().commitStandDecision(intruder, false);
                if (child == null) Performances.play(body, "fear.territory_yield", Facts.of("territory_yield_fear"));
                else Performances.play(body, "sad.protect_child_flee", Facts.of("protect_child_flee"));
                GameplayLog.event(body, "home-claim", "territory yield target={} child={} resolve={}",
                        intruder.getUUID(), child == null ? null : child.getUUID(), courage);
            }
            shelter();
            return;
        }
        if (yielded) { shelter(); return; }
        // Said once, and only to one still in the way.
        if (elapsed == LOOK && (stranger(home, intruder) || offending(home, intruder))) {
            Performances.play(body, "anger.territory_warn", Facts.of("puff_territory"));
            GameplayLog.event(body, "home-claim", "territory warn target={} site={} esteem={} wariness={} resolve={}",
                    intruder.getUUID(), home.site, contact.esteem(), contact.wariness(), courage);
        }
        if (elapsed >= LOOK && elapsed < LOOK + PUFF + PUFF / 2)
            SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), intruder.position()));
        if (elapsed == LOOK + PUFF / 2 && (stranger(home, intruder) || offending(home, intruder))) puff();
        if (elapsed < LOOK + PUFF + PUFF / 2 || home().sealed || !stranger(home, intruder) && !offending(home, intruder)) return;
        if (driveOut(intruder, courage)) elapsed = VISIT;
    }

    /** One stroke at a person, or a chase until the other yukkuri runs. True once this has come to its end or cannot come to anything. */
    boolean driveOut(LivingEntity intruder, double courage) {
        if (!(intruder instanceof YukkuriEntity peer)) {
            if (ram != null) return body.motor().current() != ram;
            if (!standsAgainst(intruder) && (courage < .45 || body.body().healthRatio() < .65)) return true;
            var trial = new RamPerson(intruder);
            if (trial.check(body).ok()) {
                // One stroke per visit: a motor refusal ends the escalation instead of retrying the same action every tick.
                if (!body.motor().run(this, trial)) return true;
                ram = trial;
            } else return SurfaceApproach.walkResult(body, RamPerson.approach(body, intruder), intruder, 1) == SurfaceApproach.Result.BLOCKED;
        } else {
            var move = chaseWalk.tick("territory_chase", body, peer.position(), 1.2, () -> body.distanceToSqr(peer) < 2.25);
            boolean blocked = move == IntentRunner.Result.EXHAUSTED || move == IntentRunner.Result.LOST;
            if (!chaseLogged) {
                chaseLogged = true;
                GameplayLog.event(body, "home-claim", "territory chase target={} route={} standoff={}",
                        peer.getUUID(), !blocked, blocked);
            }
            if (blocked) {
                SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), peer.position()));
                if (!chaseWarned && body.distanceToSqr(peer) >= 2.25) {
                    chaseWarned = true;
                    Performances.play(body, "anger.territory_warn", Facts.of("puff_territory"));
                }
            } else if (move == IntentRunner.Result.RUNNING) {
                chaseWarned = false;
            }
            if (body.distanceToSqr(peer) < 2.25 && courage > resolve(peer, body)) {
                peer.fleeFrom(body);
                YukkuriSocial.quarrelled(body, peer);
                return true;
            }
        }
        return false;
    }

    private static double resolve(YukkuriEntity actor, YukkuriEntity other) {
        return resolve(actor, SocialDisposition.contact(actor, other), actor.getBbWidth() / other.getBbWidth());
    }

    private void resolveNestVisit() {
        if (!nestVisitor(home, intruder)) { yielded = true; return; }
        var p = body.life().personality();
        var contact = SocialDisposition.contact(body, intruder);
        // Choose a reachable place along the rim and clear of both the visitor and the resident's current stand.
        var alternative = SurfaceApproach.beside(body, Vec3.atBottomCenterOf(home.site), 1.6, intruder,
                at -> at.distanceToSqr(body.position()) >= body.getBbWidth() * body.getBbWidth());
        double guard = .40 * SocialDisposition.confidence(contact.esteem()) + .30 * SocialDisposition.ramp(p.boldness(), 35, 72)
                + .30 * (1 - SocialDisposition.ramp(body.life().energy(), 25, 80)) - .65 * contact.wariness();
        double yield = .25 + .45 * SocialDisposition.ramp(p.friendliness(), 35, 75)
                + .20 * SocialDisposition.ramp(contact.closeness(), 0, 20) + (alternative == null ? 0 : .10);
        boolean declare = guard > yield && !body.body().weak() && body.body().mold() == 0 && !body.family().carry().carrying();
        yielded = !declare;
        if (declare) HomeClaim.declareHome(body, home.site);
        else {
            aside = alternative;
            Performances.play(body, "sad.nest_yield", Facts.of(""));
        }
        GameplayLog.event(body, "home-claim", "nest dispute peer={} site={} response={} guard={} yield={}",
                intruder.getUUID(), home.site, declare ? "declare" : "yield", guard, yield);
    }

    private void puff() {
        if (Performances.play(body, "anger.territory_puff", Facts.of(""))) {
            GameplayLog.event(body, "home-claim", "territory puff target={} site={}", intruder.getUUID(), home.site);
            Provocation.puffAt(body, intruder);
        }
    }

    private static double resolve(YukkuriEntity actor, SocialDisposition.Contact contact, double ratio) {
        var personality = actor.life().personality();
        return .55 * personality.boldness() / 100 + .20 * SocialDisposition.confidence(contact.esteem())
                + .25 * contact.insistence() - .5 * contact.wariness()
                + .2 * Math.clamp(ratio * actor.body().healthRatio() - 1, -1, 1);
    }

    private void shelter() {
        if (home().sealed) return;
        if (child != null && child.isAlive() && !child.isPassenger() && body.distanceToSqr(child) < RADIUS * RADIUS) {
            refugeTravel.stop();
            if (elapsed % 10 != 0) return;
            var toward = intruder.position().subtract(child.position()).multiply(1, 0, 1).normalize();
            var between = child.position().add(toward.scale((body.getBbWidth() + child.getBbWidth()) * .5));
            if (SurfaceApproach.walkResult(body, between, child, 1) != SurfaceApproach.Result.BLOCKED) return;
        }
        BlockPos refuge = home.refuge;
        var result = refugeTravel.tick("home_refuge", body, Vec3.atBottomCenterOf(refuge), 1,
                () -> body.blockPosition().distSqr(refuge) <= 2);
        if ((result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST)
                && body.blockPosition().distSqr(home.refuge) > 2
                && intruder instanceof YukkuriEntity peer) body.fleeFrom(peer);
    }

    @Override public void end(String reason) {
        if (pileMode) endStand();
        else if (guardMode) {
            if (guard != null) {
                if (guard.joined() && guard.lead() != null) welcomedPeer = guard.lead().getUUID();
                guard.end();
            }
            guard = null; intruder = null;
        }
        else endVisit();
        chaseWalk.stop();
        body.motor().cancel(this, "territory_ended");
        refugeTravel.stop();
        SurfaceApproach.stopWalking(body);
        active = false; pileMode = false; guardMode = false; learnedBowl = null; chaseLogged = false; chaseWarned = false; ram = null; child = null; aside = null;
    }

    /** A stand cut short (it fled, fell asleep, was picked up) is taken up again where it was, as long as it still matters. */
    private void endStand() {
        if (stand.over()) stand = null;
    }

    private void endVisit() {
        if (!nestVisit && !yielded && elapsed >= LOOK && intruder.isAlive() && !nearHome(home, intruder)
                && home.equals(home()) && nearHome(home, body) && body.family().adult())
            HomeClaim.declareHome(body, home.site);
        // An interruption before the look became a warning (an unrelated bout took the body) answered nothing: the same
        // visitor is a fresh encounter when the body is free again, instead of being suppressed for the rest of the visit.
        if (elapsed < LOOK || !visit(home, intruder)) intruder = null;
        else if (offence != null && offence.actor == intruder) offence = null;
    }

}
