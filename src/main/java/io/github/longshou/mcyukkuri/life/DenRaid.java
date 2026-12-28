package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.action.Await;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.DenBarrier;
import io.github.longshou.mcyukkuri.settlement.EmptyNestBalance;
import io.github.longshou.mcyukkuri.settlement.ForagePileBlockEntity;
import io.github.longshou.mcyukkuri.settlement.PileContact;
import io.github.longshou.mcyukkuri.settlement.PileTheft;
import io.github.longshou.mcyukkuri.settlement.SettlementTicker;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.social.Contest;
import io.github.longshou.mcyukkuri.social.ContestOdds;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** The scout watches a visible den. Companions answer the call by their own hunger and sight.
 * A desperate thief bites at the pile. One that can wait escapes with a single real mouthful. */
final class DenRaid implements MotorOwner {
    private static final float HUNGRY = 45, GANG_HUNGRY = 55, FULL = 65;
    private static final int SIGHT = 16, GANG = 8, SCAN_EVERY = 100, ROUTE_TICKS = 600, BITE_GAP = 60, MAX_BITES = 3, RALLY_HEARD = 60;
    // The existing snatch lunge reaches the heap at impact.
    private static final int SNATCH_TICKS = ClipMarkers.of(YukkuriAction.LUNGE_RAM.id()).ticks("impact");
    private static final Purpose LOOT = Purpose.STALL_FOOD;
    /** Outlasts any bout, so nobody takes the mouthful put down for a stand-off; the verdict frees it. The claim is not saved:
     *  after a reload the drop becomes ordinary ground food once this runs out. */
    private static final int PROTECTED_DELAY = 600;

    private final YukkuriEntity body;
    private final PileContact contact;
    private BlockPos den, camp, lastFailure, rally;
    private Vec3 lastStand;
    private final Sighting<ShelterBlockEntity> seen = new Sighting<>();
    private long rallyUntil, routeUntil, watchUntil, rushAt, lastBite, carryUntil;
    private int bites;
    private Action snatch;
    private boolean snatchDone, lootEaten, failed, crew, waiting;
    /** The real drop of the stolen mouthful put down for a puff stand-off: still this thief's claim until the verdict. */
    private ItemEntity setDown;
    private String signal, victory;
    /** The crew this scout really saw with it on this raid (目击原则): a body it never perceived is no reason to dare. */
    private final Set<UUID> crewSeen = new HashSet<>();

    DenRaid(YukkuriEntity body) { this.body = body; contact = new PileContact(body); }

    BlockPos den() { return den; }
    boolean waiting() { return waiting; }
    /** True while this raid actually sees a stocked den pile it means to raid (目击原则: a raid on an empty or unseen pile perceives no food). */
    boolean perceivesFood() {
        if (den == null || !level().hasChunkAt(den) || !(level().getBlockEntity(den) instanceof ShelterBlockEntity shelter)) return false;
        return seesPile(shelter.pile()) && shelter.pile().food() > 0;
    }
    String watchMoment() { return watchUntil > 0 ? signal : ""; }
    @Override public boolean active() { return den != null; }
    String activity() { return lootEaten || waiting || watchUntil != 0 || rushAt != 0 ? Behaviors.IDLE : Behaviors.SEEK_FOOD; }

    /** Only a shown watch or signal, or the rush to a visible site, gives away the target. */
    boolean visibleTo(YukkuriEntity observer, BlockPos site) {
        return site.equals(den) && Senses.sees(observer, body) && Senses.sees(observer, site, null)
                && (signal != null && signal.equals(body.reactionMoment()) || watchUntil == 0 && rushAt == 0 && carryUntil == 0);
    }

    private boolean hungry(float threshold) {
        return body.habitat().roaming() && body.status().identity().free() && body.family().adult()
                && !body.profile().aquatic() && !body.profile().houseBody() && !body.profile().dangerToYukkuri()
                && body.life().nutrition() < threshold && body.life().canEat() && body.life().mealTicks() == 0
                && mouth().freeForExternalWork() && !body.forageTrip().provisioningFirst() && !droppedFood();
    }

    private boolean droppedFood() {
        double reach = body.life().foodNoticeRange();
        return EventHooks.canEntityGrief(level(), body) && !level().getEntitiesOfClass(ItemEntity.class,
                body.getBoundingBox().inflate(reach), item -> item.isAlive() && !item.hasPickUpDelay() && body.distanceToSqr(item) <= reach * reach
                        && body.life().seeksFood(item.getItem()) && !body.life().foodRejected(item)
                        && Senses.sees(body, item, Cue.Need.FOOD)).isEmpty();
    }

    /** A hungry, bold enough member of a band that could scout a den, or that hears a scout's rally. Reads only. */
    boolean wants() { return wantedSite() != null; }
    BlockPos wantedSite() {
        var call = heardRally();
        if (call != null) return call;
        var found = scoutWants() ? seen.get(now()) : null;
        return found != null && !found.isRemoved() ? found.getBlockPos() : null;
    }

    private boolean scoutWants() {
        // A band's exceptional timid follower stays behind: it neither scouts nor rushes a den.
        return !body.life().personality().temperament().is(Gate.TIMID) && hungry(HUNGRY);
    }

    /** The passive clock's look (YukkuriLife.tick): remember a den it sees and no companion is already watching, so the scout is only offered once one is known. */
    void look() {
        if (den == null && scoutWants()) seen.look(now(), SCAN_EVERY, SCAN_EVERY, this::scoutDen);
    }

    private boolean sameGroup(YukkuriEntity other) {
        var group = body.settlement().groupId();
        return group != null && group.equals(other.settlement().groupId());
    }

    private ShelterBlockEntity scoutDen() {
        var shelter = visibleDen();
        if (shelter == null) return null;
        // A visible companion already watching this door gets to give the signal.
        for (var peer : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(GANG),
                y -> y != body && y.isAlive() && sameGroup(y)))
            if (body.life().seesRaid(peer, shelter.getBlockPos())) return null;
        return shelter;
    }

    /** The den of a band mate's rally this body hears now and is hungry enough to answer: its own decision from what it heard. Reads only. */
    private BlockPos heardRally() {
        if (body.life().personality().temperament().is(Gate.TIMID) || !hungry(GANG_HUNGRY)) return null;
        for (var peer : Senses.withinReach(level(), body.getEyePosition(), Cue.COMPANION_CALL, body)) {
            if (!peer.isAlive() || !sameGroup(peer)) continue;
            var site = peer.life().rallyCall();
            if (site != null && !body.life().avoidsField(site) && Senses.hears(body, peer.getEyePosition(), null, Cue.COMPANION_CALL)) return site;
        }
        return null;
    }

    /** The den this scout has just called its band to, while the call can still be heard. */
    BlockPos rallyCall() { return den != null && now() < rallyUntil ? den : null; }

    boolean plan() {
        var call = heardRally();
        if (call != null) { join(call); return true; }
        if (!wants()) return false;
        begin(seen.take(now()).getBlockPos());
        watchUntil = -1;
        return true;
    }

    private void join(BlockPos site) {
        // Hearing the scout gives a direction to look, not knowledge of the den's occupants or stock.
        begin(site);
        crew = true;
        rushAt = now() + FaceRules.Tier.SHORT.lo + Performances.notice(body);
    }

    private void begin(BlockPos site) {
        den = site;
        camp = body.settlement().group().center;
        routeUntil = now() + ROUTE_TICKS;
        bites = 0;
        failed = false;
        crew = waiting = false;
        crewSeen.clear();
    }

    /** What the scout sees of its own crew while it travels and watches: the only mates it can count on (its own memory). */
    private void rememberCrew() {
        for (var mate : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(GANG),
                y -> y != body && y.isAlive() && y.family().adult() && sameGroup(y)
                        && Senses.sees(body, y)))
            crewSeen.add(mate.getUUID());
    }

    private ShelterBlockEntity visibleDen() {
        ShelterBlockEntity best = null;
        var origin = body.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-SIGHT, -3, -SIGHT), origin.offset(SIGHT, 3, SIGHT))) {
            if (pos.distSqr(origin) > SIGHT * SIGHT || !level().hasChunkAt(pos)) continue;
            if (level().getBlockEntity(pos) instanceof ShelterBlockEntity shelter && shelter != body.habitat().shelter()
                    && !body.life().avoidsField(pos) && sees(shelter) && !visiblyEmpty(shelter)
                    && (best == null || pos.distSqr(origin) < best.getBlockPos().distSqr(origin))) best = shelter;
        }
        return best;
    }

    private boolean seesPile(ForagePileBlockEntity pile) {
        return pile != null && Senses.sees(body, pile.getBlockPos(), Cue.Need.FOOD);
    }

    private boolean visiblyEmpty(ShelterBlockEntity shelter) {
        var pile = shelter.pile();
        return seesPile(pile) && pile.food() == 0;
    }

    private boolean sees(ShelterBlockEntity shelter) {
        return Senses.sees(body, Vec3.atCenterOf(shelter.entrance()), p -> p.equals(shelter.entrance()) || p.equals(shelter.getBlockPos()), null)
                || seesPile(shelter.pile());
    }

    private boolean scout(ShelterBlockEntity shelter) {
        var door = Vec3.atBottomCenterOf(shelter.entrance());
        // A wary scout stops farther out. A door discovered close up is watched from the spot.
        var traits = body.life().personality().temperament();
        double edge = 6 + 6 * traits.timid();
        if (watchUntil < 0 && body.distanceToSqr(door) > edge * edge) {
            if (SurfaceApproach.walkResult(body, door, null, 1) == SurfaceApproach.Result.BLOCKED) return end("blocked");
            return true;
        }
        if (body.getNavigation() instanceof YukkuriGroundNavigation nav && nav.yielding()) {
            if (watchUntil > 0) watchUntil = Math.max(watchUntil, now() + 10);
            return true;
        }
        SurfaceApproach.halt(body);
        face(Vec3.atCenterOf(shelter.entrance()));
        if (watchUntil < 0) {
            int wait = 35 + (int) Math.round(35 * traits.patient() * SocialDisposition.ramp(body.life().nutrition(), 15, HUNGRY));
            boolean shown = Performances.play(body, "anger.bandit_scout", Facts.of(body.mind().pick("bandit_scout", "steal")).band(bandRole(body)));
            GameplayLog.event(body, "settlement", "den raid scout den={} wait={} shown={}", den, wait, shown);
            if (!shown) return false;
            signal = body.reactionMoment();
            watchUntil = now() + wait;
        }
        if (now() < watchUntil) return true;
        if (!sees(shelter)) return end("out_of_sight");
        if (tooRisky(shelter)) return end("risk");
        if (visiblyEmpty(shelter)) return end("den_empty");
        boolean shown = Performances.play(body, "anger.bandit_rally", band(body.mind().pick("bandit_scout", "mine")));
        GameplayLog.event(body, "settlement", "den raid rally den={} shown={}", den, shown);
        if (!shown) return false;
        signal = body.reactionMoment();
        watchUntil = 0;
        // Give the signal its short hold before walking takes over the clip.
        rushAt = now() + FaceRules.Tier.SHORT.lo;
        rallyUntil = now() + RALLY_HEARD;
        return true;
    }

    private boolean tooRisky(ShelterBlockEntity shelter) {
        if (Senses.sees(body, shelter.entrance(), null) && DenBarrier.sealed(shelter)) return true;
        int allies = 1, guards = 0, cap = body.skills().cap();
        double nerve = EmptyNestBalance.raidNerve(body.life().personality().temperament().timid(), body.life().nutrition(), HUNGRY);
        // Only what the scout really knows of its crew counts: the mates it has seen on this raid, the ones that answered this
        // raid and came with it, and the one in sight now. A hidden group adult that never travelled with it is not in the
        // count (目击原则).
        for (var mate : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(GANG),
                y -> y != body && y.isAlive() && y.family().adult() && sameGroup(y)
                        && (crewSeen.contains(y.getUUID()) || den.equals(y.life().raidDen()) || Senses.sees(body, y)))) allies++;
        for (var other : level().getEntitiesOfClass(LivingEntity.class, body.getBoundingBox().inflate(SIGHT),
                e -> e != body && e.isAlive() && !e.isSpectator() && Senses.sees(body, e))) {
            if (other instanceof YukkuriEntity peer) {
                if (peer.profile().dangerToYukkuri()) return true;
                if (!peer.family().adult() || sameGroup(peer)) continue;
                if (shelter.interior().inflate(2).contains(peer.position())) guards++;
            } else if ((other instanceof HumanNpc || other instanceof Player)
                    && SocialDisposition.contact(body, other).wariness() > nerve) return true;
        }
        return EmptyNestBalance.raidTooRisky(allies, guards, cap, nerve);
    }

    boolean tick() {
        if (lootEaten) return celebrate();
        if (carryUntil != 0) return escape();
        if (!body.habitat().roaming() || body.life().nutrition() >= FULL) return end("full");
        long now = now();
        if (body.life().avoidsField(den)) return end("driven_off");
        if (!(level().hasChunkAt(den) && level().getBlockEntity(den) instanceof ShelterBlockEntity shelter))
            return end("den_gone");
        if (waiting) {
            if (RaidCrew.watchOver(otherRaidLive(), now, routeUntil)) return end("crew_done");
            waitByDen(shelter);
            return true;
        }
        if (now >= routeUntil) return end("route_timeout");
        if (body.tickCount % 10 == 0) {
            rememberCrew();
            if (droppedFood()) return end("loose_food");
        }
        if (watchUntil != 0) return scout(shelter);
        if (rushAt != 0) {
            if (body.getNavigation() instanceof YukkuriGroundNavigation nav && nav.yielding()) {
                rushAt = Math.max(rushAt, now() + 10);
                return true;
            }
            SurfaceApproach.halt(body);
            face(Vec3.atCenterOf(shelter.entrance()));
            if (now < rushAt) return true;
            if (!sees(shelter)) return end("out_of_sight");
            if (Senses.sees(body, shelter.entrance(), null) && DenBarrier.sealed(shelter)) return end("sealed");
            rushAt = 0;
            GameplayLog.event(body, "settlement", "den raid approach den={} nutrition={}", den.toShortString(), body.life().nutrition());
        }
        if (bites >= MAX_BITES) return end("raided");
        var pile = shelter.pile();
        if (!seesPile(pile)) {
            if (snatch != null) return end("blocked");
            // A hidden store may have changed. Investigate the last sighting or the opening.
            var target = lastStand != null ? lastStand : Vec3.atBottomCenterOf(shelter.entrance());
            var route = SurfaceApproach.walkResult(body, target, null, 1.2);
            if (route == SurfaceApproach.Result.MOVING || route == SurfaceApproach.Result.WAITING) return true;
            return end("blocked");
        }
        if (pile.food() == 0) {
            if (!crew) return end("den_empty");
            // The scout already took the last portion: the crew stands by the den for its stand-off instead of calling it a defeat.
            waiting = true;
            GameplayLog.event(body, "settlement", "den raid crew wait den={} deadline={}", den.toShortString(), routeUntil);
            if (RaidCrew.watchOver(otherRaidLive(), now, routeUntil)) return end("crew_done");
            waitByDen(shelter);
            return true;
        }
        lastStand = pile.standPoint(body);
        var route = contact.approach(pile, 1.2);
        if (route == SurfaceApproach.Result.BLOCKED) return end("blocked");
        if (snatch != null) {
            if (body.motor().current() == snatch) return true;
            snatch = null;
            if (!snatchDone) return end("interrupted");
            if (route != SurfaceApproach.Result.ARRIVED) return end("blocked");
            snatchDone = false;
        } else {
            if (bites > 0 && now - lastBite < BITE_GAP) return true;
            if (route != SurfaceApproach.Result.ARRIVED) return true;
            long until = now + SNATCH_TICKS;
            var lunge = new Await(() -> {
                if (now() >= until) { snatchDone = true; return true; }
                return false;
            }, SNATCH_TICKS + 2, YukkuriAction.LUNGE_RAM.id());
            if (!body.motor().run(this, lunge)) return end("interrupted");
            snatch = lunge;
            return true;
        }
        if (!mouth().freeForExternalWork() || !body.life().canEat()) return end("serving_refused");
        int before = pile.food();
        var loot = pile.raid();
        if (loot.isEmpty()) return end("den_empty");
        if (body.life().nutrition() < HungerDrive.URGENT) {
            if (!body.life().beginMeal(loot, null, false)) {
                pile.returnFood(loot);
                return end("serving_refused");
            }
            bites++;
            lastBite = now;
            GameplayLog.event(body, "settlement", "den raid bite den={} item={} count={} bites={} stock={} -> {}",
                    den.toShortString(), loot.getItem(), loot.getCount(), bites, before, pile.food());
        } else {
            mouth().set(LOOT, loot);
            rally = rallySpot(shelter);
            carryUntil = now + 300;
            GameplayLog.event(body, "settlement", "den raid grab den={} stores taken item={} count={} holder={} stock={} -> {} rally={}",
                    den.toShortString(), loot.getItem(), loot.getCount(), LOOT, before, pile.food(), rally);
        }
        body.species().narrateTheft(SpeciesLife.witnessedTheft(body, pile.getBlockPos()));
        if (pile.food() == 0) failure("den_empty");
        PileTheft.report(level(), pile, body, before);
        return true;
    }

    private void face(Vec3 look) {
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), look));
        body.getLookControl().setLookAt(look.x, look.y, look.z);
    }

    /** Run straight out of the door, farther when more wary. An obstructed route ends with a meal here. */
    private BlockPos rallySpot(ShelterBlockEntity shelter) {
        int distance = 10 + (int) Math.round(6 * body.life().personality().temperament().timid());
        var out = shelter.entrance().relative(shelter.facing(), distance);
        for (int dy = 2; dy >= -2; dy--) {
            var spot = out.above(dy);
            if (body.life().dryStand(spot)) return spot;
        }
        return null;
    }

    private boolean escape() {
        if (mouth().purpose() != LOOT) return end("lost");
        String reason = now() >= carryUntil ? "timeout" : "blocked";
        if (now() < carryUntil && rally != null) {
            var result = SurfaceApproach.walkResult(body, Vec3.atBottomCenterOf(rally), null, 1.2);
            if (result == SurfaceApproach.Result.MOVING || result == SurfaceApproach.Result.WAITING) return true;
            if (result == SurfaceApproach.Result.ARRIVED) reason = "rally";
        }
        SurfaceApproach.halt(body);
        if (!body.life().avoidsField(den)) {
            if (reason.equals("rally")) {
                lastFailure = null;
                body.life().avoidField(den);
            }
            else failure(reason);
        }
        boolean eating = body.life().beginCarriedMeal(LOOT);
        GameplayLog.event(body, "settlement", "den raid escape reason={} den={} eating={} distance={}",
                reason, den, eating, Math.sqrt(body.blockPosition().distSqr(den)));
        if (eating) return true;
        mouth().releaseItems(LOOT, 20);
        return end("cannot_eat");
    }

    /** Out-puffed at the heap: the mouthful is put down where the thief stands (a real drop its keeper can pick up) and the thief
     *  runs, this den avoided and the camp moving on. A mouthful already put down for the stand-off is handed over in place; a
     *  world that refuses the drop leaves the thief holding it, and the defeat and the retreat still stand. */
    void repelled(YukkuriEntity keeper) {
        // Fleeing ends the raid by itself (Life.interrupt -> stop clears the den), so the site and the watching crew it sends
        // home are taken while the raid still knows them.
        var site = den;
        var watchers = crewSeeing();
        var dropped = setDown;
        setDown = null;
        if (dropped != null && dropped.isAlive()) dropped.setPickUpDelay(20);
        else dropped = mouth().releaseFirst(LOOT, 20);
        GameplayLog.event(body, "settlement", "den raid repelled den={} keeper={} dropped={}", site, keeper.getUUID(), dropped != null);
        if (dropped != null) keeper.habitat().lootReleased(dropped);
        carryUntil = 0;
        rally = null;
        failure("repelled");
        body.fleeFrom(keeper);
        // The crew that watched its own run for it; one that did not see the stand-off knows nothing of it.
        for (var mate : watchers) {
            mate.life().avoidField(site);
            mate.fleeFrom(keeper);
        }
    }

    /** The stand-off is won: the mouthful put down beside it is taken back into the free mouth, the escape clock starts over,
     *  the stand-off having used up the carry time, and the crew that watched gloats. If the put-down portion cannot be
     *  reclaimed (it is gone or the mouth is busy), the win still pays the raid: another real portion is taken from the den. */
    void held() {
        boolean holding = reclaimStandOff();
        if (!holding) holding = retakeFromDen();
        if (!holding) GameplayLog.event(body, "settlement", "den raid standoff empty den={} mouth={}", den, mouth().purpose());
        carryUntil = now() + 300;
        for (var mate : crewSeeing()) Performances.play(mate, "joy.bandit_raid_win", band(mate, mate.mind().pick("bandit_gloat", "mine")));
    }

    /** The stand-off opens: the stolen mouthful held between the lips is put down on supported ground beside the thief, still
     *  its own and untouchable until the verdict; the mouth is then free to puff. A world that refuses the drop leaves it in the mouth. */
    void standOff() {
        if (setDown != null || mouth().purpose() != LOOT) return;
        var drop = mouth().releaseFirst(LOOT, PROTECTED_DELAY);
        if (drop == null) {
            GameplayLog.event(body, "settlement", "den raid standoff setdown refused item={}", mouth().stack(LOOT).getItem());
            return;
        }
        setDown = drop;
        GameplayLog.event(body, "settlement", "den raid standoff setdown item={} count={} drop={} delay={} claimed={}",
                drop.getItem().getItem(), drop.getItem().getCount(), drop.getUUID(), PROTECTED_DELAY, body.getUUID());
    }

    /** The stand-off ended without a verdict: the mouthful put down is taken back into the free mouth, if it still lies there. */
    void standOffEnded() { reclaimStandOff(); }

    /** Reclaims the real drop put down for a stand-off in the same tick the mouth takes it; a drop already gone stays gone,
     *  and a drop refused while the mouth is busy becomes an ordinary free drop instead of staying locked. */
    private boolean reclaimStandOff() {
        if (setDown == null) return false;
        var drop = setDown;
        setDown = null;
        if (!drop.isAlive()) {
            GameplayLog.event(body, "settlement", "den raid standoff reclaim missed drop={} reason=gone", drop.getUUID());
            return false;
        }
        if (mouth().purpose() != null || !mouth().freeForExternalWork()) {
            drop.setPickUpDelay(20);
            GameplayLog.event(body, "settlement", "den raid standoff reclaim refused drop={} mouth={}", drop.getUUID(), mouth().purpose());
            return false;
        }
        var stack = drop.getItem().copy();
        drop.discard();
        mouth().set(LOOT, stack);
        GameplayLog.event(body, "settlement", "den raid standoff reclaim item={} count={} drop={}", stack.getItem(), stack.getCount(), drop.getUUID());
        return true;
    }

    /** A won stand-off whose put-down portion could not be reclaimed still takes food: the next real portion from the den pile. */
    private boolean retakeFromDen() {
        if (!mouth().freeForExternalWork() || !(level().getBlockEntity(den) instanceof ShelterBlockEntity shelter)) return false;
        var pile = shelter.pile();
        int before = pile.food();
        var loot = pile.raid();
        if (loot.isEmpty()) return false;
        mouth().set(LOOT, loot);
        GameplayLog.event(body, "settlement", "den raid standoff retake den={} item={} count={} stock={} -> {}",
                den.toShortString(), loot.getItem(), loot.getCount(), before, pile.food());
        return true;
    }

    private List<YukkuriEntity> crewSeeing() {
        return level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(2 * GANG),
                y -> y != body && y.isAlive() && sameGroup(y) && Senses.sees(y, body));
    }

    void mealFinished() { lootEaten = carryUntil != 0; }

    private boolean celebrate() {
        if (victory != null) return victory.equals(body.reactionMoment());
        // Sprint recovery owns the resting body until it catches its breath.
        if (body.species().catchingBreath()) return true;
        boolean shown = Performances.play(body, "joy.bandit_raid_win", band(body.mind().pick("bandit_gloat", "mine")));
        GameplayLog.event(body, "settlement", "den raid eaten den={} shown={}", den, shown);
        if (shown) victory = body.reactionMoment();
        return shown;
    }

    private Facts band(String event) { return band(body, event); }

    private static Facts band(YukkuriEntity member, String event) { return Facts.of(event).band(bandRole(member)); }

    /** The presentation band of a bandit: the settlement's own leader, any other bold member, or the rest. */
    private static String bandRole(YukkuriEntity member) {
        var group = member.settlement().group();
        if (group != null && member.getUUID().equals(group.leader)) return "boss";
        return member.life().personality().temperament().is(Gate.BOLDISH) ? "bold" : "";
    }

    private void cancelSnatch(String why) {
        snatchDone = false;
        if (snatch == null) return;
        body.motor().cancel(this, why);
        snatch = null;
    }

    /** The crew waits at the two stands flanking the den mouth, facing the entrance and the stand-off inside. */
    private void waitByDen(ShelterBlockEntity shelter) {
        var entrance = shelter.entrance();
        var facing = shelter.facing();
        var side = facing.getClockWise();
        boolean left = (body.getUUID().getLeastSignificantBits() & 1L) == 0;
        var stand = entrance.relative(facing, 1).relative(left ? side : side.getOpposite(), 1);
        var route = SurfaceApproach.walkResult(body, Vec3.atBottomCenterOf(stand), null, 1.2);
        if (route == SurfaceApproach.Result.MOVING || route == SurfaceApproach.Result.WAITING) return;
        SurfaceApproach.halt(body);
        face(Vec3.atCenterOf(entrance));
    }

    /** Another member of the band is still on this raid (the scout in its stand-off, escape or meal). */
    private boolean otherRaidLive() {
        var group = body.settlement().group();
        if (group == null) return false;
        return !level().getEntitiesOfClass(YukkuriEntity.class, new AABB(den).inflate(SIGHT),
                y -> y != body && y.isAlive() && group.id.equals(y.settlement().groupId())
                        && den.equals(y.life().raidDen()) && !y.life().waitingOnRaid()).isEmpty();
    }

    /** A keeper's warning only drives a raider off when it is really outmatched: the keeper's puff is clearly bigger than the
     *  thief's own (crew included), or the visible defenders outnumber the thief and the crew it sees backing it. A bandit that
     *  is not outmatched ignores the warning and keeps raiding. Returns true when the caller must not start the threat flight. */
    boolean drivenOff(YukkuriEntity guard) {
        var prize = ContestPrizes.denFood(den);
        int crew = Math.min(prize.backing(body, guard), ContestOdds.CREW_CAP);
        int defenders = visibleDefenders();
        int guardCap = guard == null ? 0 : Contest.puffCap(guard, body, prize);
        int thiefCap = guard == null ? 0 : Contest.puffCap(body, guard, prize);
        boolean outmatched = guard == null || RaidCrew.outmatched(guardCap > thiefCap, defenders, crew, body.skills().cap());
        GameplayLog.event(body, "settlement", "den raid warning den={} guard={} outmatched={} puff={}/{} defenders={} crew={} cap={}",
                den.toShortString(), guard == null ? "none" : guard.getUUID(), outmatched, guardCap, thiefCap, defenders, crew, body.skills().cap());
        if (!outmatched) return true;
        if (!body.life().avoidsField(den)) failure("driven_off");
        return carryUntil != 0;
    }

    /** Living adult yukkuri of the den seen by the thief now that stand as its defenders: owners, or bodies inside it. */
    private int visibleDefenders() {
        if (!(level().getBlockEntity(den) instanceof ShelterBlockEntity shelter)) return 0;
        var group = body.settlement().groupId();
        return level().getEntitiesOfClass(YukkuriEntity.class, new AABB(den).inflate(SIGHT, 4, SIGHT),
                y -> y != body && y.isAlive() && y.family().adult()
                        && (group == null || !group.equals(y.settlement().groupId()))
                        && (shelter.owns(y.getUUID()) || shelter.holds(y))
                        && Senses.sees(body, y)).size();
    }

    private void failure(String reason) {
        // A second defeat here costs three scold spells. Several thieves can lose the same camp only once.
        // One visit counts one defeat: the same raid that empties the heap and is then repelled does not extend its own spell.
        int avoid = !failed && den.equals(lastFailure) ? 3600 : 1200;
        failed = true;
        lastFailure = den;
        body.life().avoidField(den, avoid);
        GameplayLog.event(body, "settlement", "den raid failure den={} reason={} avoid={}", den, reason, avoid);
        var group = body.settlement().group();
        if (group != null && group.center.equals(camp)) SettlementTicker.moveCamp(body, group, den);
    }

    private boolean end(String reason) {
        GameplayLog.event(body, "settlement", "den raid ended den={} reason={} bites={} nutrition={}",
                den.toShortString(), reason, bites, body.life().nutrition());
        if (!body.life().avoidsField(den)) {
            if (reason.equals("blocked") || reason.equals("den_empty") || reason.equals("route_timeout") || reason.equals("risk"))
                failure(reason);
            else {
                if (bites > 0) lastFailure = null;
                if (!reason.equals("loose_food") && !reason.equals("full")) body.life().avoidField(den);
            }
        }
        return false;
    }

    void stop() {
        if (den == null) return;
        if (setDown != null) {
            if (setDown.isAlive()) setDown.setPickUpDelay(20);
            setDown = null;
        }
        cancelSnatch("den_raid_stopped");
        lootEaten = false;
        lastStand = null;
        rally = null;
        crew = waiting = false;
        crewSeen.clear();
        signal = victory = null;
        watchUntil = rushAt = carryUntil = rallyUntil = 0;
        SurfaceApproach.stopWalking(body);
        den = null;
    }

    void save(CompoundTag tag) {
        if (lastFailure != null) tag.putLong("LastFailedDen", lastFailure.asLong());
        if (carryUntil == 0 || mouth().purpose() != LOOT) return;
        var escape = new CompoundTag();
        escape.putLong("Den", den.asLong());
        escape.putLong("Camp", camp.asLong());
        if (rally != null) escape.putLong("Rally", rally.asLong());
        escape.putLong("Remaining", carryUntil - now());
        tag.put("RaidEscape", escape);
    }

    boolean load(CompoundTag tag) {
        lastFailure = tag.contains("LastFailedDen") ? BlockPos.of(tag.getLong("LastFailedDen")) : null;
        if (!tag.contains("RaidEscape")) return false;
        var escape = tag.getCompound("RaidEscape");
        den = BlockPos.of(escape.getLong("Den"));
        camp = BlockPos.of(escape.getLong("Camp"));
        rally = escape.contains("Rally") ? BlockPos.of(escape.getLong("Rally")) : null;
        carryUntil = now() + escape.getLong("Remaining");
        return true;
    }

    private MouthOccupancy mouth() { return body.component(YukkuriComponents.MOUTH); }
    @Override public String ownerId() { return "den_raid"; }

    private ServerLevel level() { return (ServerLevel) body.level(); }
    private long now() { return level().getGameTime(); }
}
