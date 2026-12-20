package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.List;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** The part a member plays in a running wild event (ADOPTION, ABANDONMENT or CARD), offered to the body's chooser: it yields to physiology, restraint and danger, and holds against ordinary wants once begun. */
public final class WildEventGoal extends DriveGoal {
    private final YukkuriEntity entity;
    private final GoTo.Travel travel = new GoTo.Travel();
    private BlockPos retreatGoal;
    public WildEventGoal(YukkuriEntity entity){super(entity);this.entity=entity;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    @Override protected boolean eligible(){
        if (!WildEvents.reserved(entity) || entity.life().mealTicks()!=0 || entity.life().hasUrgentNeed()) return false;
        var scene = WildEventData.get((ServerLevel) entity.level()).controlling(entity.getUUID());
        return scene != null && scene.kind != WildEventData.Kind.BADGE_ARC
                && WildEvents.safe(entity) && !entity.dailyLife().active() && !entity.social().active();
    }
    @Override protected List<Desire> wants() {
        var scene = WildEventData.get((ServerLevel) entity.level()).controlling(entity.getUUID());
        if (scene == null) return List.of();
        return List.of(Desire.offer("event", "member", scene.id, 62, 0, Tier.ORDINARY,
                () -> List.of(scene.phase), () -> "kind=" + scene.kind));
    }
    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return true; }
    @Override public boolean stillValid() { return true; }
    @Override public Commitment commitment() { return Commitment.HARD; }
    @Override public ExecutorGate.Step advance() { step(); return ExecutorGate.Step.RUNNING; }
    @Override public void end(String reason) { retreatGoal = null; travel.stop(); entity.getNavigation().stop(); }
    private void step() {
        var level=(ServerLevel)entity.level();var scene=WildEventData.get(level).controlling(entity.getUUID());if(scene==null)return;
        if(scene.kind==WildEventData.Kind.CARD){GroupCards.move(entity,scene,travel);return;}
        Entity target=scene.player==null?null:level.getPlayerByUUID(scene.player);
        if(target==null && scene.members.size()>1)target=level.getEntity(scene.members.getFirst());
        if(target==null||target==entity)return;
        entity.getLookControl().setLookAt(target,25,25);
        if(scene.kind==WildEventData.Kind.ABANDONMENT) {
            if(scene.phaseTicks<80){retreatGoal=null;travel.stop();entity.getNavigation().stop();return;}
            if(retreatGoal==null||entity.distanceToSqr(Vec3.atBottomCenterOf(retreatGoal))<=1
                    ||!travel.admits(entity,Vec3.atBottomCenterOf(retreatGoal))) {
                Vec3 away=entity.position().subtract(target.position()).multiply(1,0,1).normalize();
                BlockPos goal=BlockPos.containing(entity.position().add(away.scale(3)));
                retreatGoal=entity.life().dryStand(goal)?goal:null;
            }
            if(retreatGoal!=null) {
                var stand=Vec3.atBottomCenterOf(retreatGoal);
                travel.tick("event_retreat",entity,stand,.7,level.getGameTime()+120,()->entity.distanceToSqr(stand)<=1);
            }
        } else if(entity.distanceToSqr(target)>9) {
            Entity follow=target;
            var move=travel.tick("event_follow",entity,follow.position(),.75,level.getGameTime()+200,
                    ()->entity.distanceToSqr(follow)<=9);
            if(move==IntentRunner.Result.EXHAUSTED||move==IntentRunner.Result.LOST)
                WildEvents.finish(level,scene,WildEventData.Phase.INTERRUPTED,"unreachable_player");
        } else {travel.stop();entity.getNavigation().stop();}
    }
}
