package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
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
import io.github.longshou.mcyukkuri.life.Expulsion;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.RamPerson;
import io.github.longshou.mcyukkuri.motor.geom.RamContact;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.DenBarrier;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.YukkuriSocial;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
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
    // A pile keeper that does not back away walks up to a thief it saw or heard (at most 8 s) before it turns to warn; its eyes cover 16 blocks.
    private static final int APPROACH_MAX = 160;
    private static final double APPROACH_NEAR = 3.5, PILE_SITE_REACH = 16, PILE_BODY_REACH = 18;
    private static final int PUFF = ClipMarkers.of("puff").length();
    // A yield walk round the nest rim happens at waddle pace, so it needs more than one puff.
    private static final int NEST_VISIT = LOOK + 4 * PUFF;
    private static final int VISIT = LOOK + 2 * PUFF + ClipMarkers.of(RamContact.CLIP).length();
    private final YukkuriEntity body;
    private record Home(BlockPos site, BlockPos mouth, BlockPos refuge, boolean sealed, boolean softNest) {}
    private Home home;
    private LivingEntity intruder;
    /** A taking from a guarded food pile ({@code pile}) makes the heap itself the home; any other offence is harm at the keeper's own home. */
    private record Offence(BlockPos site, LivingEntity actor, boolean pile) {}
    private record Seen(Home home, LivingEntity intruder, boolean nest, boolean pile) {}
    private Offence offence;
    private Seen seen;
    private boolean pileMode, approached, chaseLogged, chaseWarned;
    private int approachTicks;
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
        if (pileOffenceLive()) return new Home(offence.site, offence.site, offence.site, false, false);
        return baseHome();
    }

    private Home baseHome() {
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

    private boolean available() {
        var identity=body.status().identity();
        return body.isAlive() && !body.inert() && !body.isPassenger() && !body.isPanicking() && !body.status().reactions().threat().holdingStance()
                && !body.profile().houseBody() && (!body.profile().aquatic() || pileOffenceLive()) && !body.profile().dangerToYukkuri()
                && !body.settlement().society().slave() && identity != Identity.STOCK
                && !body.isCommandPlaying() && !body.operations().active() && body.life().mealTicks() == 0
                && !body.isInWaterOrBubble() && !body.isOnFire() && !body.life().hasUrgentNeed();
    }

    private static boolean nearHome(Home at, LivingEntity visitor) {
        return at.mouth.distToCenterSqr(visitor.getX(), visitor.getY(), visitor.getZ()) <= RADIUS * RADIUS
                || at.refuge.distToCenterSqr(visitor.getX(), visitor.getY(), visitor.getZ()) <= RADIUS * RADIUS;
    }

    private boolean visit(Home at, LivingEntity visitor) {
        return visitor.isAlive() && !visitor.isRemoved() && visitor.level() == body.level()
                && !visitor.isSpectator() && nearHome(at, visitor) && !raiding(at, visitor);
    }

    private boolean raiding(Home at, LivingEntity visitor) {
        return body.habitat().witnessedRaid(at.site, visitor.getUUID())
                || visitor instanceof YukkuriEntity peer && body.life().seesRaid(peer, at.site);
    }

    private boolean nestVisitor(Home at, LivingEntity visitor) {
        return at.softNest && body.family().adult() && visitor instanceof YukkuriEntity peer && peer != body
                && visit(at, peer) && !peer.isPassenger() && !peer.profile().dangerToYukkuri() && Recognition.recognizes(body, peer)
                && !FamilyNest.sameNest(body, peer) && !body.family().courting(peer) && body.hasLineOfSight(peer)
                && !(body.getNavigation() instanceof YukkuriGroundNavigation nav && nav.inEncounterWith(peer))
                && at.site.distToCenterSqr(peer.getX(), peer.getY(), peer.getZ()) <= 4;
    }

    private boolean stranger(Home at, LivingEntity visitor) {
        if (visitor == body || !visit(at, visitor) || !body.hasLineOfSight(visitor)) return false;
        if (visitor instanceof YukkuriEntity peer) {
            if (!Senses.sees(body, peer)) return false;
            if (peer.profile().dangerToYukkuri() || peer.isPassenger() || !Recognition.recognizes(body, peer)
                    || Bonds.careOrMate(body, peer) || Bonds.sameGroupId(body, peer)
                    || FamilyNest.sameNest(body, peer) || SocialDisposition.caringContact(body, peer) || body.pet().housemate(peer)
                    || body.family().courting(peer)) return false;
            var den = body.habitat().shelter();
            var claim = HomeClaim.of(body);
            if (den != null && den.owns(peer.getUUID()) || claim != null && claim.members.contains(peer.getUUID())) return false;
            var contact = SocialDisposition.contact(body, peer);
            if (contact.fear() < BondLevels.AFFECTION_FEAR_LIMIT && SocialDisposition.toleratesStrangeYoung(body, peer, contact))
                return false;
            return contact.closeness() < BondLevels.TRUST_FAMILIAR || contact.fear() >= BondLevels.AFFECTION_FEAR_LIMIT;
        }
        if (!(visitor instanceof Player || visitor instanceof HumanNpc)
                || visitor.getUUID().equals(body.pet().owner())
                || visitor instanceof Player player && body.life().seeksOfferedFood(player)) return false;
        var contact = SocialDisposition.contact(body, visitor);
        return contact.closeness() < BondLevels.TRUST_FAMILIAR || contact.fear() >= BondLevels.AFFECTION_FEAR_LIMIT;
    }

    /**
     * Actual harm or a lift attempt counts even when the resident knows this player, but never from its own owner: a pet shrinks, trembles or
     * pleads at its keeper (the struck stance and the care refusals, by its owner-fear weight) and does not guard its home against it.
     */
    public void offended(Player player) {
        if (body.pet().ownedBy(player.getUUID())) return;
        var at = baseHome();
        if (at == null || !nearHome(at, body) || !visit(at, player)) return;
        offended(at.site, player, false);
    }

    /**
     * Someone took food from the heap at {@code site}: the keeper defends it wherever it stands, even without a home of its own.
     * Never against its own owner, and never against a predator (which it flees by the ordinary threat reaction).
     */
    public void offended(BlockPos site, LivingEntity actor, boolean pile) {
        if (body.pet().ownedBy(actor.getUUID()) || actor instanceof YukkuriEntity peer && peer.profile().dangerToYukkuri()) return;
        GameplayLog.event(body, "home-claim", "territory offended target={} site={} pile={}", actor.getUUID(), site, pile);
        if (pile && backsAway(actor)) return;
        offence = new Offence(site.immutable(), actor, pile);
        seen = null;
        scanAt = body.level().getGameTime();
    }

    /**
     * A pile keeper too timid to stand backs away from the thief the moment it notices, never toward the heap. The flight
     * outranks whatever errand the keeper is in; this Goal shares the life errands' priority and could not interrupt them.
     * The offence is not kept, so the yield happens once.
     */
    private boolean backsAway(LivingEntity actor) {
        if (body.inert()) return false;
        var contact = SocialDisposition.contact(body, actor);
        double ratio = actor instanceof YukkuriEntity ? body.getBbWidth() / actor.getBbWidth() : 1;
        double courage = resolve(body, contact, ratio);
        if (familiar(contact) || !yieldsTo(courage, actor)) return false;
        Performances.play(body, "fear.territory_yield", Facts.of("afraid"));
        GameplayLog.event(body, "home-claim", "territory yield target={} child={} resolve={} ratio={}", actor.getUUID(), null, courage, ratio);
        body.fleeFrom(actor);
        return true;
    }

    private boolean pileOffenceLive() {
        return offence != null && offence.pile && offence.actor.isAlive() && !offence.actor.isRemoved() && offence.actor.level() == body.level()
                && !offence.actor.isSpectator() && (offence.site.distToCenterSqr(offence.actor.getX(), offence.actor.getY(), offence.actor.getZ())
                <= PILE_SITE_REACH * PILE_SITE_REACH || body.distanceToSqr(offence.actor) <= PILE_BODY_REACH * PILE_BODY_REACH);
    }

    /** The offender is still where this offence can be answered: near the heap or the keeper for a pile, near the home otherwise. */
    private boolean present(Home at, LivingEntity visitor) {
        return offence != null && offence.pile && offence.actor == visitor && offence.site.equals(at.site) ? pileOffenceLive() : visit(at, visitor);
    }

    private boolean offending(Home at, LivingEntity visitor) {
        return offence != null && offence.actor == visitor && offence.site.equals(at.site) && present(at, visitor);
    }

    private LivingEntity visitor(Home at) {
        return body.level().getEntitiesOfClass(LivingEntity.class, new AABB(at.mouth).minmax(new AABB(at.refuge)).inflate(RADIUS),
                visitor -> visitor != intruder
                        && (at.softNest && visitor instanceof YukkuriEntity ? nestVisitor(at, visitor) : stranger(at, visitor)))
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
    }

    /** The stationary declaration yields to a new encounter, which the normal territory goal owns. */
    public boolean declarationChallenged() {
        if (!available() || !body.onGround() || body.level().getGameTime() < scanAt) return false;
        var at = home();
        return at != null && (pileOffenceLive() || nearHome(at, body)) && (offence != null && offending(at, offence.actor) || visitor(at) != null);
    }

    /** Passive clock scan: observes the current intruder or pile thief; offers only read what was seen here. */
    public void look() {
        if (active || body.level().isClientSide) return;
        long now = body.level().getGameTime();
        if (now < scanAt) return;
        scanAt = now + 10;
        if (offence != null && offence.pile && !pileOffenceLive()) offence = null;
        if (body.groupInteraction().active() || !available() || !body.onGround()) { seen = null; return; }
        var current = home();
        if (current == null || home == null || !current.site.equals(home.site)) intruder = null;
        if (current == null || !pileOffenceLive() && !nearHome(current, body)) { offence = null; seen = null; return; }
        if (offence != null && !offending(current, offence.actor)) offence = null;
        LivingEntity candidate;
        if (offence != null) candidate = offence.actor;
        else {
            if (intruder != null && visit(current, intruder)) { seen = null; return; }
            candidate = visitor(current);
        }
        if (candidate == null) { seen = null; return; }
        seen = new Seen(current, candidate, nestVisitor(current, candidate), offence != null && offence.pile && offence.actor == candidate);
    }

    @Override protected boolean eligible() {
        return !body.level().isClientSide && (active || !body.groupInteraction().active()) && available();
    }

    @Override protected List<Desire> wants() {
        if (active) return stillValid() ? List.of(offer(home, intruder, pileMode, nestVisit)) : List.of();
        if (seen == null || !body.onGround() || !seen.intruder.isAlive() || seen.intruder.isRemoved()
                || seen.intruder.level() != body.level() || !present(seen.home, seen.intruder)) return List.of();
        return List.of(offer(seen.home, seen.intruder, seen.pile, seen.nest));
    }

    private Desire offer(Home at, LivingEntity target, boolean pile, boolean nest) {
        return Desire.offer("territory", pile ? "pile" : nest ? "nest" : "guard", target.getUUID(),
                pile ? 95 : 85, 0, Tier.URGENT,
                () -> List.of(at.site, target.getUUID(), body.life().isSleeping(), body.blockPosition()),
                () -> "site=" + at.site + " target=" + target.getUUID() + " pile=" + pile + " nest=" + nest);
    }

    @Override public boolean refusesWhenDeclined() { return true; }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (seen == null || body.groupInteraction().active() || !available() || !body.onGround()) return false;
        var current = home();
        if (current == null || !current.site.equals(seen.home.site) || !present(current, seen.intruder)) { seen = null; return false; }
        if (body.life().isSleeping()) {
            body.life().wakeForDanger("territory");
            scanAt = body.level().getGameTime() + LOOK;
            var target = seen.intruder;
            seen = null;
            GameplayLog.event(body, "home-claim", "territory woke target={} site={}", target.getUUID(), current.site);
            return false;
        }
        home = current;
        intruder = seen.intruder;
        nestVisit = seen.nest;
        pileMode = seen.pile;
        seen = null;
        HomeClaim.interruptDeclaration(body);
        active = true; elapsed = 0; yielded = false; approached = false; approachTicks = 0; chaseLogged = false; chaseWarned = false;
        child = body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(RADIUS),
                y -> y.isAlive() && body.family().caresFor(y) && Recognition.recognizes(body, y))
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
        EcologyMovement.halt(body);
        return true;
    }

    @Override public boolean stillValid() {
        var current = home();
        return active && !body.groupInteraction().active() && available() && current != null && current.site.equals(home.site)
                && present(home, intruder) && elapsed < (nestVisit ? (aside != null ? NEST_VISIT : LOOK + PUFF + 1) : VISIT)
                && !(intruder instanceof YukkuriEntity peer && (SocialDisposition.caringContact(body, peer) || FamilyNest.sameNest(body, peer)));
    }

    @Override public Commitment commitment() { return active ? Commitment.SOFT : Commitment.NONE; }

    @Override public ExecutorGate.Step advance() {
        step();
        return stillValid() ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
    }

    /** A keeper that stands its ground first walks up to the thief of its pile (bounded); true while that walk is still going. */
    private boolean approachThief() {
        if (!pileMode || approached) return false;
        boolean person = !(intruder instanceof YukkuriEntity);
        var contact = SocialDisposition.contact(body, intruder);
        double courage = resolve(body, contact, person ? 1 : body.getBbWidth() / intruder.getBbWidth());
        body.getLookControl().setLookAt(intruder, 30, 30);
        if ((yieldsTo(courage, intruder) && !familiar(contact)) || body.distanceToSqr(intruder) <= APPROACH_NEAR * APPROACH_NEAR || ++approachTicks > APPROACH_MAX) {
            approached = true;
            return false;
        }
        var toward = body.position().subtract(intruder.position()).multiply(1, 0, 1);
        var stand = intruder.position().add(toward.lengthSqr() < 1e-4 ? Vec3.ZERO : toward.normalize().scale(2.5));
        if (SurfaceApproach.walkResult(body, stand, intruder, 1.2) == SurfaceApproach.Result.BLOCKED) approached = true;
        return !approached;
    }

    private static boolean familiar(SocialDisposition.Contact contact) {
        return contact.closeness() >= BondLevels.TRUST_FAMILIAR && contact.fear() < BondLevels.AFFECTION_FEAR_LIMIT;
    }

    private boolean yieldsTo(double courage, LivingEntity against) {
        return TerritoryResponse.yields(body.family().adult(), body.body().weak() || body.body().mold() > 0, body.family().carry().carrying(), courage,
                against instanceof YukkuriEntity peer ? resolve(peer, body) : Double.NaN);
    }

    private void step() {
        if (raiding(home, intruder)) return;
        // A noise at the pile warrants looking that way. Approach and warn only once the thief is in sight.
        if (pileMode && !Senses.sees(body, intruder)) {
            if (elapsed > 0 || ++approachTicks > APPROACH_MAX) { elapsed = VISIT; return; }
            var look = Vec3.atCenterOf(home.site);
            EcologyMovement.halt(body);
            body.getLookControl().setLookAt(look.x, look.y, look.z);
            SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), look));
            return;
        }
        if (approachThief()) return;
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
        double ratio = person ? 1 : body.getBbWidth() / intruder.getBbWidth();
        var contact = SocialDisposition.contact(body, intruder);
        double courage = resolve(body, contact, ratio);
        if (intruder instanceof Player player && player.isSprinting() && contact.wariness() >= .8
                && body.distanceToSqr(player) < 4 && courage < .30 && HomeClaim.displaced(body, player)) return;
        var response = TerritoryResponse.respond(pileMode, pileMode && familiar(contact), yieldsTo(courage, intruder), person);
        if (response == TerritoryResponse.Response.YIELD) {
            if (!yielded) {
                if (ram != null) body.motor().cancel(this, "territory_yielded");
                yielded = true;
                if (child == null) Performances.play(body, "fear.territory_yield", Facts.of("afraid"));
                else Performances.play(body, "sad.protect_child_flee", Facts.of("protect_child_flee"));
                GameplayLog.event(body, "home-claim", "territory yield target={} child={} resolve={} ratio={}",
                        intruder.getUUID(), child == null ? null : child.getUUID(), courage, ratio);
                // A pile keeper backs away from the thief; it never runs toward the heap or the nest the thief stands at.
                if (pileMode) body.fleeFrom(intruder);
            }
            if (!pileMode) shelter();
            return;
        }
        if (yielded) { if (!pileMode) shelter(); return; }
        if (elapsed == LOOK) {
            // A keeper with food stashed in its cheeks spits it out before it opens its mouth to warn.
            if (pileMode) body.component(YukkuriComponents.MOUTH).spitForAlarm("pile_guard");
            boolean warned = Performances.play(body, "anger.territory_warn", Facts.of("puff"));
            if (pileMode && warned && response != TerritoryResponse.Response.COMPLAIN && intruder instanceof YukkuriEntity thief
                    && Senses.sees(body, thief) && Expulsion.perceived(thief, body)) Expulsion.driveOff(thief, body, home.site);
            GameplayLog.event(body, "home-claim", "territory warn target={} site={} esteem={} wariness={} resolve={}",
                    intruder.getUUID(), home.site, contact.esteem(), contact.wariness(), courage);
        }
        if (elapsed >= LOOK && elapsed < LOOK + PUFF + PUFF / 2)
            SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), intruder.position()));
        if (response == TerritoryResponse.Response.COMPLAIN) {
            // A friend took food: one mild complaint, no puff, chase or bump.
            if (elapsed >= LOOK + PUFF / 2) elapsed = VISIT;
            return;
        }
        if (elapsed == LOOK + PUFF / 2 && (stranger(home, intruder) || offending(home, intruder))) puff();
        if (elapsed < LOOK + PUFF + PUFF / 2 || home().sealed || !stranger(home, intruder) && !offending(home, intruder)) return;
        if (person) {
            if (ram != null || courage < .45 || body.body().healthRatio() < .65) return;
            var trial = new RamPerson(intruder);
            if (trial.check(body).ok()) {
                // One stroke per visit: a motor refusal ends the escalation instead of retrying the same action every tick.
                if (body.motor().run(this, trial)) ram = trial;
                else elapsed = VISIT;
            } else if (SurfaceApproach.walkResult(body, RamPerson.approach(body, intruder), intruder, 1) == SurfaceApproach.Result.BLOCKED) {
                elapsed = VISIT;
            }
        } else {
            var peer = (YukkuriEntity) intruder;
            var move = chaseWalk.tick("territory_chase", body, peer.position(), 1.2, body.level().getGameTime() + 120,
                    () -> body.distanceToSqr(peer) < 2.25);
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
                    Performances.play(body, "anger.territory_warn", Facts.of("puff"));
                }
            } else if (move == IntentRunner.Result.RUNNING) {
                chaseWarned = false;
            }
            if (body.distanceToSqr(peer) < 2.25 && courage > resolve(peer, body)) {
                peer.fleeFrom(body);
                YukkuriSocial.quarrelled(body, peer);
                elapsed = VISIT;
            }
        }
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
                body.level().getGameTime() + 200, () -> body.blockPosition().distSqr(refuge) <= 2);
        if ((result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST)
                && body.blockPosition().distSqr(home.refuge) > 2
                && intruder instanceof YukkuriEntity peer) body.fleeFrom(peer);
    }

    @Override public void end(String reason) {
        if (!pileMode && !nestVisit && !yielded && elapsed >= LOOK && intruder.isAlive() && !nearHome(home, intruder)
                && home.equals(home()) && nearHome(home, body) && body.family().adult())
            HomeClaim.declareHome(body, home.site);
        // An interruption before the look became a warning (an unrelated bout took the body) answered nothing: the same
        // visitor is a fresh encounter when the body is free again, instead of being suppressed for the rest of the visit.
        if (elapsed < LOOK) intruder = null;
        else if (offence != null && offence.actor == intruder) offence = null;
        chaseWalk.stop();
        body.motor().cancel(this, "territory_ended");
        refugeTravel.stop();
        SurfaceApproach.stopWalking(body);
        active = false; pileMode = false; chaseLogged = false; chaseWarned = false; ram = null; child = null; aside = null;
    }

}
