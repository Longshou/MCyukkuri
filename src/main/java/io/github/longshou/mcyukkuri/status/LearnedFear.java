package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.GroupInteractionGoal;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.FearBand;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Witnesses write to the normal directed relation. Retreat is a short use of ordinary ground movement. */
public final class LearnedFear {
    static final int WITNESS_RANGE = 8;
    private static final int WITNESS_INTERVAL = 200;
    private static final int FIRE_RANGE = 3;
    private static final int WARNING_TICKS = 20;
    private static final int RETREAT_BUDGET = 120, NEST_BUDGET = 260, SETTLE = 40;
    private static final double NEST_REACH = 24, NEST_MINIMUM = 3;
    private static final float HUNGRY = 20;

    private LearnedFear() {}

    public static boolean eligible(YukkuriEntity body) {
        if ((!Reactions.prey(body) && !Reactions.freeInHat(body)) || body.body().dying() || body.life().isSleeping()
                || body.isInWaterOrBubble()) return false;
        var identity = body.status().identity();
        return (identity.free() || identity.companion()) && !body.settlement().society().slave();
    }

    public static void witnessed(YukkuriEntity victim, LivingEntity holder, String incident) {
        if (victim.level().isClientSide || holder==victim) return;
        for (var witness : victim.level().getEntitiesOfClass(YukkuriEntity.class, victim.getBoundingBox().inflate(WITNESS_RANGE),
                body -> body!=victim && body!=holder && eligible(body) && !body.operations().active()
                        && body.distanceToSqr(victim)<=WITNESS_RANGE*WITNESS_RANGE
                        && Senses.sawHarm(body, victim, holder))) {
            if (!remember(witness, victim, holder, incident)) continue;
            // The wound or hit has already supplied the startle. Learning whom to fear still matters.
            if (holder instanceof YukkuriEntity peer && witness.mind().sinceWitnessShock() == 0
                    && GroupInteractionGoal.casualWitness(witness, victim, peer)) continue;
            Performances.play(witness, "fear.learned_witness", Facts.of("learned_witness_fear").band(witness.isPanicking() ? witness.panicBand() : "").to(holder));
        }
    }

    static boolean remember(YukkuriEntity witness, YukkuriEntity victim, LivingEntity holder, String incident) {
        var personality = witness.life().personality();
        var before = personality.relation(holder.getUUID());
        // Its own hit by the holder, or a lesson from the same holder a moment ago, already anchors this memory.
        if (!witness.status().reactions().threat().takeLesson(holder.getUUID(), victim.level().getGameTime(), WITNESS_INTERVAL)) return false;
        int gain = 6+Math.round(9*(100-personality.boldness())/100f);
        if (!witness.family().adult()) gain = (gain+1)/2;
        personality.relationshipChanged(holder.getUUID(),0,gain);
        int after = personality.fear(holder.getUUID());
        if (after==before.fear()) return false;
        GameplayLog.event(witness,"threat","fear learned holder={} victim={} incident={} fear={} -> {}",
                holder.getUUID(),victim.getUUID(),incident,before.fear(),after);
        return true;
    }

    public static boolean waryOf(YukkuriEntity body, Entity holder) {
        if (body.pet().ownedBy(holder.getUUID()))
            return SocialDisposition.ownerDread(body, holder.getUUID()) >= OwnerFear.REFUGE_DREAD;
        return body.life().personality().fearBand(holder.getUUID())!=FearBand.NORMAL;
    }

    public static boolean hungerOverrides(YukkuriEntity body) {
        return body.life().nutrition()<HUNGRY;
    }

    /** A retreat from a learned fear, a blow from its owner or a remembered fire: an urgent offer of this body's Drive, executed here. */
    public static final class RetreatGoal extends DriveGoal {
        /** What it retreats from: a holder (or the owner whose blow sent it home) or a fire. */
        private record Cause(LivingEntity holder, BlockPos fire, boolean struck) {}
        private final YukkuriEntity body;
        private Cause found;
        private LivingEntity holder;
        private BlockPos fire;
        private Vec3 stand;
        private Path route;
        /** A retreat to its own nest from its owner (a longer walk than the bolt): it holds until it gets there, not only while the owner is near. */
        private boolean toNest;
        /** Sent home by its owner's blow (StruckResponse), not by a learned cue; and arrived, cowering at the doorway. */
        private boolean struck, home;
        /** How the retreat ended (null while it goes on). */
        private String outcome;
        private int ticks, replans, settleWait;
        private long nextScan;
        private BlockPos lastBody, lastDanger;

        public RetreatGoal(YukkuriEntity body) {
            super(body);
            this.body=body;
            setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));
        }

        private boolean available() {
            boolean struckHome = body.status().reactions().threat().hasHomeRequest();
            return LearnedFear.eligible(body) && Reactions.free(body) && !body.isLeashed() && !body.isPanicking()
                    && !body.life().hotFloor().active() && (struckHome || !hungerOverrides(body));
        }

        private boolean harmlessPeer(LivingEntity source) {
            return source instanceof YukkuriEntity peer && (peer.profile().dangerToYukkuri() ? body.myon().brave()
                    : SocialDisposition.caringContact(body, peer) || body.status().reactions().threat().seesPeerFlee(peer));
        }

        @Override protected boolean eligible() { return available(); }

        @Override protected List<Desire> wants() {
            var held = body.drive().held();
            if (held != null && held.executor() == this && stillValid()) return List.of(held.desire());
            var cause = candidate();
            return cause == null ? List.of() : List.of(offer(cause));
        }

        private Desire offer(Cause cause) {
            Object key = cause.holder() != null ? cause.holder().getUUID() : cause.fire();
            var danger = cause.holder() != null ? cause.holder().blockPosition() : cause.fire();
            int fear = cause.holder() == null ? 50 : body.life().personality().fear(cause.holder().getUUID());
            boolean predator = cause.holder() instanceof YukkuriEntity y && y.profile().dangerToYukkuri();
            double distance = cause.holder() == null ? 0.0 : body.distanceTo(cause.holder());
            double pull = Math.max(cause.struck() ? 90.0 : 0.0,
                    io.github.longshou.mcyukkuri.perception.DangerMath.liveDangerPull(predator, fear, distance));
            return Desire.offer("danger", "retreat", key, pull, 0, Tier.URGENT,
                    () -> java.util.List.of(body.blockPosition(), danger), () -> (cause.struck() ? "struck" : "learned") + " retreat");
        }

        /** The danger this body would retreat from now; the scan repeats on its own cadence and writes only that memo. */
        private Cause candidate() {
            var sender = body.status().reactions().threat().peekHomeRequest();
            if (sender != null) return new Cause(sender, null, true);
            long now = body.level().getGameTime();
            if (now >= nextScan) {
                nextScan = now + WARNING_TICKS;
                found = scan();
            }
            return found != null && (found.holder() != null ? found.holder().isAlive() && found.holder().level() == body.level()
                    : burning(found.fire())) ? found : null;
        }

        private Cause scan() {
            LivingEntity nearest = null;
            double best = Double.POSITIVE_INFINITY;
            for (var source : body.level().getEntitiesOfClass(LivingEntity.class, body.getBoundingBox().inflate(3))) {
                if (source == body || !source.isAlive() || source instanceof Player player && (player.isSpectator() || player.isInvisible())
                        || !body.hasLineOfSight(source)) continue;
                double distance = body.distanceToSqr(source);
                // A strange person is kept off by the attitude it takes (social/PersonGoal); only its own owner is fled home from here.
                if (harmlessPeer(source) || PunishmentReaction.isHuman(source) && !body.pet().ownedBy(source.getUUID())) continue;
                double radius = SocialDisposition.learnedRetreatRadius(body, source, body.life().personality().relation(source.getUUID()));
                if (radius > 0 && distance <= radius * radius && distance < best && changed(source.blockPosition())) { nearest = source; best = distance; }
            }
            if (nearest != null) return new Cause(nearest, null, false);
            var burning = body.body().remembersBurn() ? nearbyFire() : null;
            return burning == null ? null : new Cause(null, burning, false);
        }

        private BlockPos nearbyFire() {
            var origin=body.blockPosition();
            BlockPos closest=null;
            double best=FIRE_RANGE*FIRE_RANGE;
            for(var pos : BlockPos.betweenClosed(origin.offset(-FIRE_RANGE,-1,-FIRE_RANGE),origin.offset(FIRE_RANGE,1,FIRE_RANGE))){
                double distance=body.distanceToSqr(Vec3.atCenterOf(pos));
                if(distance>best||!changed(pos)||!burning(pos))continue;
                var hit=body.level().clip(new ClipContext(body.getEyePosition(),Vec3.atCenterOf(pos),
                        ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,body));
                if(hit.getType()!=HitResult.Type.MISS&&!hit.getBlockPos().equals(pos))continue;
                best=distance;closest=pos.immutable();
            }
            return closest;
        }

        private boolean burning(BlockPos pos) {
            if(!body.level().hasChunkAt(pos))return false;
            var state=body.level().getBlockState(pos);
            return state.is(BlockTags.FIRE)||state.getFluidState().is(FluidTags.LAVA)||CampfireBlock.isLitCampfire(state);
        }

        private boolean changed(BlockPos danger) {
            return !body.blockPosition().equals(lastBody)||!danger.equals(lastDanger);
        }

        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            var cause = candidate();
            if (cause == null) return false;
            holder = cause.holder(); fire = cause.fire(); struck = cause.struck();
            found = null;
            outcome = null;
            ticks=replans=settleWait=0;
            lastBody=body.blockPosition();
            lastDanger=holder==null?fire:holder.blockPosition();
            // The blow was its warning: a struck body sets off at once.
            if (struck) { body.status().reactions().threat().clearHomeRequest(); ticks=WARNING_TICKS-1; return true; }
            if (holder != null && body.pet().ownedBy(holder.getUUID()))
                Performances.play(body, "fear.learned_cue_owner", Facts.of("learned_cue_owner").to(holder));
            else Performances.play(body, "fear.learned_cue", Facts.of(holder == null ? "fire_fear" : "learned_cue_fear").to(holder));
            GameplayLog.limited(body,"threat","learned_cue",200,"learned retreat cue holder={} fire={}",
                    holder==null?null:holder.getUUID(),fire);
            return true;
        }

        @Override public boolean stillValid() {
            return ticks<(toNest?NEST_BUDGET:RETREAT_BUDGET)
                    && (toNest||struck ? holder.isAlive()&&holder.level()==body.level()
                    : holder!=null ? holder.isAlive()&&holder.level()==body.level()&&body.distanceToSqr(holder)<64&&waryOf(body,holder)
                                       && !harmlessPeer(holder)
                                     : fire!=null&&body.body().remembersBurn()&&burning(fire));
        }

        @Override public ExecutorGate.Step advance() {
            if (ticks >= (toNest ? NEST_BUDGET : RETREAT_BUDGET)) return ExecutorGate.Step.DONE;
            step();
            if (home) return ticks >= NEST_BUDGET ? ExecutorGate.Step.DONE : ExecutorGate.Step.RUNNING;
            if (outcome == null) return ticks >= (toNest ? NEST_BUDGET : RETREAT_BUDGET) ? ExecutorGate.Step.DONE : ExecutorGate.Step.RUNNING;
            return outcome.equals("blocked") || outcome.equals("no_route") ? ExecutorGate.Step.FAILED : ExecutorGate.Step.DONE;
        }

        private void step() {
            var danger=holder==null?Vec3.atCenterOf(fire):holder.position();
            if(++ticks<=WARNING_TICKS){
                body.getLookControl().setLookAt(danger.x,danger.y,danger.z);
                if(ticks<WARNING_TICKS)return;
                // Wait briefly if knockback left the body airborne/tumbling before deciding the nest route is blocked.
                if (struck && (!body.onGround() || body.component(YukkuriComponents.BODY_ROLL).tumbling()) && settleWait++ < 20) {
                    ticks = WARNING_TICKS - 1;
                    return;
                }
                if(!struck&&body.distanceToSqr(danger)>9){ticks=RETREAT_BUDGET;return;}
                var navigation=body.getNavigation();
                var flight=body.status().reactions().threat().flight();
                // Afraid of its own owner it goes to its own nest when it has one in reach; any other danger gets the short bolt.
                boolean toOwnerNest = holder != null && body.pet().ownedBy(holder.getUUID());
                route = toOwnerNest ? flight.nestRoute(danger, reach(), struck ? 0 : NEST_MINIMUM) : null;
                if(route!=null&&SurfaceApproach.startRetreat(body,route,struck?1.4:1.2)){toNest=true;
                    GameplayLog.event(body,"threat","{} retreat to nest stand={} distance={} holder={}",cause(),route.getTarget(),Math.round(body.position().distanceTo(Vec3.atBottomCenterOf(route.getTarget()))),holder.getUUID());}
                // The way home closed while it waited to move: log the real block reason and fall back to the ordinary struck bolt.
                else if(struck){
                    String reason = toOwnerNest ? (route == null ? flight.nestBlock() : "start_refused") : "not_owner";
                    GameplayLog.event(body, "threat", "struck retreat nest blocked reason={} onGround={} holder={}", reason, body.onGround(), holder == null ? null : holder.getUUID());
                    finish("blocked");body.status().reactions().threat().boltFrom(holder);return;
                }
                else route=flight.retreatRoute(danger,5);
                if(!toNest&&(route==null||!SurfaceApproach.startRetreat(body,route,1.2))){finish("no_route");return;}
                stand=Vec3.atBottomCenterOf(route.getTarget());
                route=navigation.getPath();
                return;
            }
            var navigation=body.getNavigation();
            if(home){
                // Home: it stays at its doorway a moment, trembling and watching the one it fled from, before life goes on.
                navigation.stop();
                body.getLookControl().setLookAt(danger.x,danger.y,danger.z);
                return;
            }
            if(toNest){
                if(body.distanceToSqr(stand)<4)finish("nest");
                else if(navigation.isDone()||navigation.getPath()==null){
                    if ((!body.onGround() || body.component(YukkuriComponents.BODY_ROLL).tumbling()) && settleWait++ < 20) return;
                    // The walk stopped short (a re-plan, a hop, a passer-by): plan the way again, a few times, before giving up.
                    var flight = body.status().reactions().threat().flight();
                    route=replans++<3?flight.nestRoute(danger,reach(),0):null;
                    if(route==null||!SurfaceApproach.startRetreat(body,route,struck?1.4:1.2)){
                        String reason = replans > 3 ? "replans" : route == null ? flight.nestBlock() : "start_refused";
                        GameplayLog.event(body, "threat", "{} retreat nest blocked reason={} replans={} onGround={} holder={}",
                                cause(), reason, replans, body.onGround(), holder == null ? null : holder.getUUID());
                        finish("blocked");
                    } else route=navigation.getPath();
                }
                return;
            }
            if(body.distanceToSqr(stand)<1)finish("away");
            else if(navigation.isDone()||navigation.getPath()!=route
                    ||holder!=null&&!body.status().reactions().threat().flight().clearsThreat(route,danger))finish("blocked");
        }

        private double reach() { return struck ? StruckResponse.HOME_REACH : NEST_REACH; }
        private String cause() { return struck ? "struck" : "learned"; }

        private void finish(String outcome) {
            int suppressed = GameplayLog.admit(body, "threat", cause() + "_" + outcome, 200);
            if (suppressed >= 0) {
                var danger=holder==null?Vec3.atCenterOf(fire):holder.position();
                GameplayLog.limitedEvent(body,"threat",suppressed,"{} retreat end result={} holder={} fire={} stand={} distance={}",
                        cause(),outcome,holder==null?null:holder.getUUID(),fire,stand,body.position().distanceTo(danger));
            }
            ticks=NEST_BUDGET;
            this.outcome=outcome;
            if(outcome.equals("nest")){
                home=true;
                ticks=NEST_BUDGET-SETTLE;
                SurfaceApproach.halt(body);
                Performances.play(body, "fear.learned_nest_settle", Facts.of("learned_nest_safe").to(holder));
            }
        }

        @Override public void end(String reason) {
            SurfaceApproach.halt(body);
            toNest=struck=home=false;
            outcome=null;found=null;
            holder=null;fire=null;stand=null;route=null;
            nextScan=body.level().getGameTime()+WITNESS_INTERVAL;
        }
    }
}
