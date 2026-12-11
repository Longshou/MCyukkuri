package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Await;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.ForagePileBlockEntity;
import io.github.longshou.mcyukkuri.settlement.PileTheft;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * A hungry bandit takes food from an occupied, stocked den it can see, bite by bite, through the shelter's own food pile and the normal meal.
 * It walks to the heap's feeding side when that is inside reach, else to the door, faces the food and lunges a snatch before every bite.
 * Group mates within {@link #GANG} that are also hungry follow the same den, so the gang stays visible. A driven-off, emptied or timed-out
 * raid ends with the den avoided for the usual scold spell, so the retry meets a different situation.
 */
final class DenRaid implements MotorOwner {
    // 45 is the street-theft hunger line (StallTheft); a mate raiding the den lowers the bar to 55; 65 is a full belly for a raider.
    private static final float HUNGRY = 45, GANG_HUNGRY = 55, FULL = 65;
    // Sight 16 and bites of 3 spaced 60 ticks are the old raid scene's numbers; the walk gets 600 ticks, half the old whole-scene limit.
    private static final int SIGHT = 16, GANG = 8, SCAN_EVERY = 100, ROUTE_TICKS = 600, BITE_GAP = 60, MAX_BITES = 3;
    // The mouth reaches the heap from here; the old 2.5-block halt left the taking unseen from outside the door.
    private static final double CONTACT = 1.35;
    // One puff threat beat before marching to the den, and one snatch beat (lunge launch and impact) before each bite.
    private static final int PUFF_TICKS = 26, SNATCH_TICKS = 14;
    private static final double SNATCH_FACING = 20;

    private final YukkuriEntity body;
    private BlockPos den;
    private long nextScan, routeUntil, lastBite;
    private int bites;
    private Action puff, snatch;
    private boolean puffDone, snatchDone, standDecided, atPile;

    DenRaid(YukkuriEntity body) { this.body = body; }

    BlockPos den() { return den; }
    @Override public boolean active() { return den != null; }
    String activity() { return Behaviors.SEEK_FOOD; }

    private boolean bandit() {
        var group = body.settlement().group();
        return body.status().identity() == Identity.WILD_SETTLEMENT && body.family().adult()
                && group != null && group.kind == SettlementData.Kind.BANDITS;
    }

    boolean plan() {
        long now = now();
        if (now < nextScan || !bandit() || body.life().nutrition() >= GANG_HUNGRY || !body.life().canEat() || body.life().mealTicks() > 0
                || !body.component(YukkuriComponents.MOUTH).freeForExternalWork()) return false;
        nextScan = now + SCAN_EVERY;
        var shelter = body.life().nutrition() < HUNGRY ? visibleDen() : gangDen();
        if (shelter == null || !body.life().reachable(shelter.entrance(), false)) return false;
        den = shelter.getBlockPos().immutable();
        routeUntil = now + ROUTE_TICKS;
        bites = 0;
        lastBite = 0;
        puff = snatch = null;
        puffDone = snatchDone = standDecided = atPile = false;
        SurfaceApproach.halt(body);
        var aim = Vec3.atCenterOf(shelter.entrance());
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), aim));
        body.getLookControl().setLookAt(aim.x, aim.y, aim.z);
        Performances.play(body, "anger.den_raid_plan", Facts.of("mine"));
        GameplayLog.event(body, "settlement", "den raid approach den={} nutrition={} stock={} residents={}",
                den.toShortString(), body.life().nutrition(), shelter.food(), shelter.occupants());
        return true;
    }

    /** The nearest stocked, occupied den in sight that this body is not already keeping away from. */
    private ShelterBlockEntity visibleDen() {
        ShelterBlockEntity best = null;
        var origin = body.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-SIGHT, -3, -SIGHT), origin.offset(SIGHT, 3, SIGHT))) {
            if (pos.distSqr(origin) > SIGHT * SIGHT || !level().hasChunkAt(pos)) continue;
            if (level().getBlockEntity(pos) instanceof ShelterBlockEntity shelter && raidable(shelter) && sees(shelter)
                    && (best == null || pos.distSqr(origin) < best.getBlockPos().distSqr(origin))) best = shelter;
        }
        return best;
    }

    /** The den a hungry group mate within {@link #GANG} is already raiding. */
    private ShelterBlockEntity gangDen() {
        var group = body.settlement().groupId();
        for (var mate : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(GANG),
                p -> p != body && p.isAlive() && group.equals(p.settlement().groupId()) && p.life().raidDen() != null)) {
            if (level().getBlockEntity(mate.life().raidDen()) instanceof ShelterBlockEntity shelter && raidable(shelter)) return shelter;
        }
        return null;
    }

    private boolean raidable(ShelterBlockEntity shelter) {
        return shelter != body.habitat().shelter() && shelter.occupants() > 0 && shelter.food() > 0 && shelter.sound()
                && !body.life().avoidsField(shelter.getBlockPos());
    }

    private boolean sees(ShelterBlockEntity shelter) {
        return Senses.sees(body, Vec3.atCenterOf(shelter.entrance()), p -> p.equals(shelter.entrance()) || p.equals(shelter.getBlockPos()), null);
    }

    boolean tick() {
        if (body.life().nutrition() >= FULL) return end("full", false);
        long now = now();
        if (now >= routeUntil) return end("route_timeout", true);
        if (!(level().hasChunkAt(den) && level().getBlockEntity(den) instanceof ShelterBlockEntity shelter) || !shelter.sound())
            return end("den_gone", true);
        if (body.life().avoidsField(den)) return end("driven_off", true);
        if (bites >= MAX_BITES || bites > 0 && shelter.food() == 0) return end("raided", true);
        if (!puffDone) {
            SurfaceApproach.halt(body);
            var aim = Vec3.atCenterOf(shelter.entrance());
            SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), aim));
            body.getLookControl().setLookAt(aim.x, aim.y, aim.z);
            if (puff != null) {
                if (body.motor().current() == puff) return true;
                puff = null;
                puffDone = true;
            } else {
                long until = now + PUFF_TICKS;
                var beat = new Await(() -> now() >= until, PUFF_TICKS + 2, YukkuriAction.PUFF.id());
                if (body.motor().run(this, beat)) { puff = beat; return true; }
                puffDone = true;
            }
        }
        var pile = shelter.pile();
        var stand = stand(shelter, pile);
        if (body.distanceToSqr(stand) > CONTACT * CONTACT) {
            cancelSnatch("left_stand");
            if (SurfaceApproach.walkResult(body, stand, null, 1.2) == SurfaceApproach.Result.BLOCKED) {
                if (!atPile) return end("blocked", true);
                // The heap's feeding side is walled off: raid from the door instead of giving up.
                SurfaceApproach.stopWalking(body);
                atPile = false;
            }
            return true;
        }
        SurfaceApproach.halt(body);
        var look = pile != null ? pile.touchPoint() : Vec3.atCenterOf(shelter.getBlockPos());
        float yaw = SurfaceApproach.yaw(body.position(), look);
        SurfaceApproach.face(body, yaw);
        body.getLookControl().setLookAt(look.x, look.y, look.z);
        if (snatch != null) {
            if (body.motor().current() == snatch) return true;
            snatch = null;
            if (!snatchDone) return true;
            snatchDone = false;
        } else {
            if (bites > 0 && now - lastBite < BITE_GAP || body.life().mealTicks() > 0) return true;
            if (Math.abs(Mth.wrapDegrees(yaw - body.getYRot())) > SNATCH_FACING) return true;
            long until = now + SNATCH_TICKS;
            snatchDone = false;
            var lunge = new Await(() -> {
                if (now() >= until) { snatchDone = true; return true; }
                return false;
            }, SNATCH_TICKS + 2, YukkuriAction.LUNGE_RAM.id());
            if (body.motor().run(this, lunge)) snatch = lunge;
            return true;
        }
        var loot = shelter.raid();
        if (loot.isEmpty()) return end("den_empty", true);
        if (!body.life().beginMeal(loot, null, false)) {
            shelter.returnFood(loot);
            return end("serving_refused", true);
        }
        bites++;
        lastBite = now;
        body.species().narrate("steal");
        GameplayLog.event(body, "settlement", "den raid bite den={} item={} count={} bites={} nutrition={}",
                den.toShortString(), loot.getItem(), loot.getCount(), bites, body.life().nutrition());
        PileTheft.report(level(), shelter.pile(), body);
        return true;
    }

    /** The heap's feeding side when the body can walk there; otherwise the door it raids through. */
    private Vec3 stand(ShelterBlockEntity shelter, ForagePileBlockEntity pile) {
        if (!standDecided) {
            atPile = pile != null && body.life().reachable(pile.standCell(), false);
            standDecided = true;
        }
        return atPile && pile != null ? pile.standPoint(body) : Vec3.atBottomCenterOf(shelter.entrance());
    }

    private void cancelPuff(String why) {
        puffDone = true;
        if (puff == null) return;
        body.motor().cancel(this, why);
        puff = null;
    }

    private void cancelSnatch(String why) {
        snatchDone = false;
        if (snatch == null) return;
        body.motor().cancel(this, why);
        snatch = null;
    }

    /** Ends the raid; every end but a full belly keeps the body away from the den afterwards. */
    private boolean end(String reason, boolean avoid) {
        GameplayLog.event(body, "settlement", "den raid ended den={} reason={} bites={} nutrition={}",
                den.toShortString(), reason, bites, body.life().nutrition());
        cancelPuff("den_raid_ended");
        cancelSnatch("den_raid_ended");
        if (avoid) body.life().avoidField(den);
        return false;
    }

    void stop() {
        cancelPuff("den_raid_stopped");
        cancelSnatch("den_raid_stopped");
        puffDone = standDecided = atPile = false;
        if (den == null) return;
        SurfaceApproach.stopWalking(body);
        den = null;
    }

    @Override public String ownerId() { return "den_raid"; }

    private ServerLevel level() { return (ServerLevel) body.level(); }
    private long now() { return level().getGameTime(); }
}
