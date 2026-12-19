package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.List;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcs;

/** The part a member plays in a running wild event, offered to the body's chooser: it yields to physiology, restraint and danger, and holds against ordinary wants once begun. */
public final class WildEventGoal extends DriveGoal {
    private final YukkuriEntity entity;
    private final boolean badge;
    private final GoTo.Travel travel = new GoTo.Travel();
    public WildEventGoal(YukkuriEntity entity, boolean badge){super(entity);this.entity=entity;this.badge=badge;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    @Override protected boolean eligible(){
        if (!WildEvents.reserved(entity) || entity.life().mealTicks()!=0
                || entity.life().hasUrgentNeed() && !(badge && BadgeArcs.handlesFoodHunger(entity))) return false;
        if (entity.outing().onEscortLead()) {
            var scene = WildEventData.get((ServerLevel) entity.level()).controlling(entity.getUUID());
            if (scene != null && WildEvents.optionalPerformance(scene.kind, scene.card)) return false;
        }
        if (badge) return BadgeArcs.running(entity) && BadgeArcs.canMove(entity);
        return !BadgeArcs.running(entity) && WildEvents.safe(entity) && !entity.dailyLife().active() && !entity.social().active();
    }
    @Override protected List<Desire> wants() {
        var scene = WildEventData.get((ServerLevel) entity.level()).controlling(entity.getUUID());
        if (scene == null) return List.of();
        return List.of(Desire.offer("event", badge ? "badge" : "member", scene.id, badge ? 88 : 62, 0, Tier.ORDINARY,
                () -> List.of(scene.phase), () -> "kind=" + scene.kind));
    }
    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return true; }
    @Override public boolean stillValid() { return true; }
    @Override public Commitment commitment() { return Commitment.HARD; }
    @Override public ExecutorGate.Step advance() { step(); return ExecutorGate.Step.RUNNING; }
    @Override public void end(String reason) { travel.stop(); entity.getNavigation().stop(); }
    private void step() {
        var level=(ServerLevel)entity.level();var scene=WildEventData.get(level).controlling(entity.getUUID());if(scene==null)return;
        if(scene.kind==WildEventData.Kind.CARD){GroupCards.move(entity,scene,travel);return;}
        if(scene.kind==WildEventData.Kind.BADGE_ARC){BadgeArcs.move(entity,scene);return;}
        Entity target=scene.player==null?null:level.getPlayerByUUID(scene.player);
        if(target==null && scene.members.size()>1)target=level.getEntity(scene.members.getFirst());
        if(target==null||target==entity)return;
        entity.getLookControl().setLookAt(target,25,25);
        if(scene.kind==WildEventData.Kind.ABANDONMENT) {
            if(scene.phaseTicks<80){entity.getNavigation().stop();return;}
            if(scene.phaseTicks%20==0) {
                Vec3 away=entity.position().subtract(target.position()).multiply(1,0,1).normalize();
                BlockPos goal=BlockPos.containing(entity.position().add(away.scale(3)));
                if(entity.life().dryStand(goal))entity.life().navigate(goal,.7,false);
            }
        } else if(entity.distanceToSqr(target)>9 && scene.phaseTicks%20==0) {
            if(!entity.life().navigate(target.blockPosition(),.75,false))WildEvents.finish(level,scene,WildEventData.Phase.INTERRUPTED,"unreachable_player");
        } else if(entity.distanceToSqr(target)<=9)entity.getNavigation().stop();
    }
}
