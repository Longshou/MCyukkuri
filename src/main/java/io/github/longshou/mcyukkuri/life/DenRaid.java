package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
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
import io.github.longshou.mcyukkuri.settlement.ForagePileBlockEntity;
import io.github.longshou.mcyukkuri.settlement.PileTheft;
import io.github.longshou.mcyukkuri.settlement.SettlementTicker;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** The scout watches a visible den. Companions answer the call by their own hunger and sight.
 * A desperate thief bites at the door. One that can wait escapes with a single real mouthful. */
final class DenRaid implements MotorOwner {
    private static final float HUNGRY = 45, GANG_HUNGRY = 55, FULL = 65;
    private static final int SIGHT = 16, GANG = 8, SCAN_EVERY = 100, ROUTE_TICKS = 600, BITE_GAP = 60, MAX_BITES = 3;
    private static final double CONTACT = 1.35;
    // The existing snatch lunge reaches the heap at impact.
    private static final int SNATCH_TICKS = ClipMarkers.of(YukkuriAction.LUNGE_RAM.id()).ticks("impact");
    private static final double SNATCH_FACING = 20;
    private static final Purpose LOOT = Purpose.STALL_FOOD;

    private final YukkuriEntity body;
    private BlockPos den, camp, lastFailure, rally;
    private long nextScan, routeUntil, watchUntil, rushAt, lastBite, carryUntil;
    private int bites;
    private Action snatch;
    private boolean snatchDone, standDecided, atPile, lootEaten;
    private String victory;

    DenRaid(YukkuriEntity body) { this.body = body; }

    BlockPos den() { return den; }
    @Override public boolean active() { return den != null; }
    String activity() { return lootEaten || watchUntil > 0 || rushAt != 0 ? Behaviors.IDLE : Behaviors.SEEK_FOOD; }

    private boolean hungry(float threshold) {
        return body.habitat().roaming() && body.status().identity().free() && body.family().adult()
                && !body.profile().aquatic() && !body.profile().houseBody() && !body.profile().dangerToYukkuri()
                && body.life().nutrition() < threshold && body.life().canEat() && body.life().mealTicks() == 0
                && mouth().freeForExternalWork() && !body.forageTrip().provisioningFirst() && !droppedFood();
    }

    private boolean droppedFood() {
        double reach = body.life().foodNoticeRange();
        return EventHooks.canEntityGrief(level(), body) && !level().getEntitiesOfClass(ItemEntity.class,
                body.getBoundingBox().inflate(reach), item -> item.isAlive() && body.distanceToSqr(item) <= reach * reach
                        && body.life().seeksFood(item.getItem()) && !body.life().foodRejected(item)
                        && Senses.sees(body, item, Cue.Need.FOOD)).isEmpty();
    }

    boolean plan() {
        if (now() < nextScan || !hungry(HUNGRY)) return false;
        nextScan = now() + SCAN_EVERY;
        var shelter = visibleDen();
        if (shelter == null) return false;
        // A visible companion already watching this door gets to give the signal.
        for (var peer : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(GANG),
                y -> y != body && y.isAlive() && body.settlement().groupId().equals(y.settlement().groupId())
                        && Senses.sees(body, y)))
            if (shelter.getBlockPos().equals(peer.life().raidDen())) return false;
        begin(shelter.getBlockPos());
        watchUntil = -1;
        return true;
    }

    boolean join(BlockPos site) {
        if (!hungry(GANG_HUNGRY) || body.life().avoidsField(site)) return false;
        // Hearing the scout gives a direction to look, not knowledge of the den's occupants or stock.
        begin(site);
        // The scout uses the feeding side. A companion snatches through the opening without pushing past it.
        standDecided = true;
        rushAt = now() + FaceTier.Tier.SHORT.lo + Performances.notice(body);
        return true;
    }

    private void begin(BlockPos site) {
        den = site;
        camp = body.settlement().group().center;
        routeUntil = now() + ROUTE_TICKS;
        bites = 0;
    }

    private ShelterBlockEntity visibleDen() {
        ShelterBlockEntity best = null;
        var origin = body.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-SIGHT, -3, -SIGHT), origin.offset(SIGHT, 3, SIGHT))) {
            if (pos.distSqr(origin) > SIGHT * SIGHT || !level().hasChunkAt(pos)) continue;
            if (level().getBlockEntity(pos) instanceof ShelterBlockEntity shelter && sees(shelter) && raidable(shelter)
                    && (best == null || pos.distSqr(origin) < best.getBlockPos().distSqr(origin))) best = shelter;
        }
        return best;
    }

    private boolean raidable(ShelterBlockEntity shelter) {
        return shelter != body.habitat().shelter() && shelter.occupants() > 0 && shelter.food() > 0 && shelter.sound()
                && !body.life().avoidsField(shelter.getBlockPos());
    }

    private boolean sees(ShelterBlockEntity shelter) {
        return Senses.sees(body, Vec3.atCenterOf(shelter.entrance()), p -> p.equals(shelter.entrance()) || p.equals(shelter.getBlockPos()), null)
                || shelter.pile() != null && Senses.sees(body, shelter.pile().getBlockPos(), Cue.Need.FOOD);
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
        SurfaceApproach.halt(body);
        face(Vec3.atCenterOf(shelter.entrance()));
        if (watchUntil < 0) {
            int wait = 35 + (int) Math.round(35 * traits.patient() * SocialDisposition.ramp(body.life().nutrition(), 15, HUNGRY));
            watchUntil = now() + wait;
            boolean shown = Performances.play(body, "neutral.bandit_scout", Facts.of(body.mind().pick("bandit_scout", "steal")));
            GameplayLog.event(body, "settlement", "den raid scout den={} wait={} shown={}", den, wait, shown);
        }
        if (now() < watchUntil) return true;
        if (!sees(shelter) || tooRisky(shelter)) return end("risk");
        if (shelter.food() == 0) return end("den_empty");
        watchUntil = 0;
        // Give the signal its short hold before walking takes over the clip.
        rushAt = now() + FaceTier.Tier.SHORT.lo;
        boolean shown = Performances.play(body, "anger.bandit_rally", band(body.mind().pick("bandit_scout", "mine")));
        GameplayLog.event(body, "settlement", "den raid rally den={} shown={}", den, shown);
        for (var witness : Senses.witnesses(level(), body.position(), body.blockPosition(), Cue.COMPANION_CALL, body)) {
            var mate = witness.body();
            if (mate.distanceToSqr(body) <= GANG * GANG && body.settlement().groupId().equals(mate.settlement().groupId()))
                mate.life().answerRaid(den);
        }
        return true;
    }

    private boolean tooRisky(ShelterBlockEntity shelter) {
        if (Senses.sees(body, shelter.entrance(), null) && DenBarrier.sealed(shelter)) return true;
        int allies = 1, guards = 0, cap = body.skills().cap();
        double nerve = 1 - body.life().personality().temperament().timid() * SocialDisposition.ramp(body.life().nutrition(), 15, HUNGRY);
        for (var other : level().getEntitiesOfClass(LivingEntity.class, body.getBoundingBox().inflate(SIGHT),
                e -> e != body && e.isAlive() && !e.isSpectator() && Senses.sees(body, e))) {
            if (other instanceof YukkuriEntity peer) {
                if (peer.profile().dangerToYukkuri()) return true;
                if (!peer.family().adult()) continue;
                if (body.settlement().groupId().equals(peer.settlement().groupId())) allies++;
                else if (shelter.owns(peer.getUUID())) guards++;
            } else if ((other instanceof HumanNpc || other instanceof Player)
                    && SocialDisposition.contact(body, other).wariness() > nerve) return true;
        }
        return Math.min(guards, cap) * (1 - nerve) > Math.min(allies, cap) * nerve;
    }

    boolean tick() {
        if (lootEaten) return celebrate();
        if (carryUntil != 0) return escape();
        if (!body.habitat().roaming() || body.life().nutrition() >= FULL) return end("full");
        long now = now();
        if (now >= routeUntil) return end("route_timeout");
        if (body.life().avoidsField(den)) return end("driven_off");
        if (!(level().hasChunkAt(den) && level().getBlockEntity(den) instanceof ShelterBlockEntity shelter))
            return end("den_gone");
        if (body.tickCount % 10 == 0 && droppedFood()) return end("loose_food");
        if (watchUntil != 0) return scout(shelter);
        if (rushAt != 0) {
            SurfaceApproach.halt(body);
            face(Vec3.atCenterOf(shelter.entrance()));
            if (now < rushAt) return true;
            if (!sees(shelter)) return end("out_of_sight");
            if (shelter.food() == 0) return end("den_empty");
            if (!raidable(shelter)) return end("den_gone");
            rushAt = 0;
            GameplayLog.event(body, "settlement", "den raid approach den={} nutrition={} stock={} residents={}",
                    den.toShortString(), body.life().nutrition(), shelter.food(), shelter.occupants());
        }
        if (bites >= MAX_BITES) return end("raided");
        var pile = shelter.pile();
        var stand = stand(shelter, pile);
        if (body.distanceToSqr(stand) > CONTACT * CONTACT) {
            cancelSnatch("left_stand");
            if (SurfaceApproach.walkResult(body, stand, null, 1.2) == SurfaceApproach.Result.BLOCKED) {
                if (!atPile) return end("blocked");
                SurfaceApproach.stopWalking(body);
                atPile = false;
            }
            return true;
        }
        SurfaceApproach.halt(body);
        float yaw = face(pile != null ? pile.touchPoint() : Vec3.atCenterOf(den));
        if (snatch != null) {
            if (body.motor().current() == snatch) return true;
            snatch = null;
            if (!snatchDone) return end("interrupted");
            snatchDone = false;
        } else {
            if (bites > 0 && now - lastBite < BITE_GAP) return true;
            if (Math.abs(Mth.wrapDegrees(yaw - body.getYRot())) > SNATCH_FACING) return true;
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
        int before = shelter.food();
        var loot = shelter.raid();
        if (loot.isEmpty()) return end("den_empty");
        if (body.life().nutrition() < HungerDrive.URGENT) {
            if (!body.life().beginMeal(loot, null, false)) {
                shelter.returnFood(loot);
                return end("serving_refused");
            }
            bites++;
            lastBite = now;
            GameplayLog.event(body, "settlement", "den raid bite den={} item={} count={} bites={} stock={} -> {}",
                    den.toShortString(), loot.getItem(), loot.getCount(), bites, before, shelter.food());
        } else {
            mouth().set(LOOT, loot);
            rally = rallySpot(shelter);
            carryUntil = now + 300;
            GameplayLog.event(body, "settlement", "den raid grab den={} stores taken item={} count={} holder={} stock={} -> {} rally={}",
                    den.toShortString(), loot.getItem(), loot.getCount(), LOOT, before, shelter.food(), rally);
        }
        body.species().narrate("steal");
        PileTheft.report(level(), pile, body);
        if (shelter.food() == 0 && !body.life().avoidsField(den)) failure("den_empty");
        return true;
    }

    private float face(Vec3 look) {
        float yaw = SurfaceApproach.yaw(body.position(), look);
        SurfaceApproach.face(body, yaw);
        body.getLookControl().setLookAt(look.x, look.y, look.z);
        return yaw;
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

    private Facts band(String event) {
        return Facts.of(event).band(body.life().personality().temperament().is(Gate.BOLDISH) ? "bold" : "");
    }

    /** The heap's feeding side when the body can walk there; otherwise the door it raids through. */
    private Vec3 stand(ShelterBlockEntity shelter, ForagePileBlockEntity pile) {
        if (!standDecided) {
            atPile = pile != null && body.life().reachable(pile.standCell(), false);
            standDecided = true;
        }
        return atPile && pile != null ? pile.standPoint(body) : Vec3.atBottomCenterOf(shelter.entrance());
    }

    private void cancelSnatch(String why) {
        snatchDone = false;
        if (snatch == null) return;
        body.motor().cancel(this, why);
        snatch = null;
    }

    boolean drivenOff() {
        failure("driven_off");
        return carryUntil != 0;
    }

    private void failure(String reason) {
        // A second defeat here costs three scold spells. Several thieves can lose the same camp only once.
        int avoid = den.equals(lastFailure) ? 3600 : 1200;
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
        cancelSnatch("den_raid_stopped");
        standDecided = atPile = lootEaten = false;
        victory = null;
        watchUntil = rushAt = carryUntil = 0;
        SurfaceApproach.stopWalking(body);
        den = null;
    }

    private MouthOccupancy mouth() { return body.component(YukkuriComponents.MOUTH); }
    @Override public String ownerId() { return "den_raid"; }

    private ServerLevel level() { return (ServerLevel) body.level(); }
    private long now() { return level().getGameTime(); }
}
