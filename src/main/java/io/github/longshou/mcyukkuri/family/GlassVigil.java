package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.GlassSight;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.action.Bash;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.GlassPress;
import io.github.longshou.mcyukkuri.motor.action.PaneOpening;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.Effort;
import io.github.longshou.mcyukkuri.social.EcologyPresentation;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Set;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

/** The land family search's one stop at a visible barrier. The motor owns the press and the ram; each stretch of body work is one
 *  {@link Leg} run by an {@link IntentRunner}, whose result is how the vigil learns it ended. */
final class GlassVigil {
    private enum Phase { APPROACH, PRESS, WAIT, MEET, RAM, CROSS, FAREWELL }

    /** One stretch of body actions run in order; the runner reports how it ended (DONE only when every action finished). */
    private static final class Leg implements Intent {
        private final String id;
        private final ArrayDeque<Action> steps=new ArrayDeque<>();
        private final long deadline;
        private boolean finished;
        private final Method way=new Method() {
            @Override public String id() { return id; }
            @Override public Feasibility applicable() { return Feasibility.pass(); }
            @Override public Set<Reason> reduces() { return Set.of(); }
            @Override public Step next() {
                var action=steps.poll();
                return action!=null?new Step.Do(action):new Step.Wait(()->finished=true,1,id+"_done");
            }
        };
        Leg(String id,long deadline,Action... actions) { this.id=id; this.deadline=deadline; steps.addAll(List.of(actions)); }
        @Override public String id() { return id; }
        @Override public boolean satisfied() { return finished; }
        @Override public long deadline() { return deadline; }
        @Override public List<Method> methods() { return List.of(way); }
    }
    private final FamilyLife family;
    private final YukkuriEntity parent;
    private YukkuriEntity child;
    private BlockPos glass;
    private PaneOpening opening;
    private Phase phase;
    private IntentRunner leg;
    private long deadline, ramAt;
    private int childSettledTicks, hiddenTicks;
    private boolean childPressing;
    private String farewellReason;
    private static final int WEARY_TICKS=200, HIDDEN_GRACE_TICKS=40;

    GlassVigil(FamilyLife family) { this.family=family; parent=family.entity(); }
    boolean active() { return child!=null; }
    boolean tracks(java.util.UUID id) { return child != null && child.getUUID().equals(id); }
    boolean holdsPane(BlockPos pane) { return active() && pane != null && pane.equals(glass); }
    boolean callingTo(YukkuriEntity target) { return child==target && (phase==Phase.WAIT || phase==Phase.MEET); }
    boolean finishing() { return active() && (phase==Phase.RAM || phase==Phase.CROSS || phase==Phase.FAREWELL); }
    String activity() {
        return switch (phase) {
            case FAREWELL -> Behaviors.GLASS_FAREWELL;
            case PRESS -> Behaviors.GLASS_WATCH;
            case WAIT, MEET -> watch();
            case APPROACH, RAM, CROSS -> Behaviors.SEARCH_FAMILY;
        };
    }

    /** The watch shown between calls; it droops over the last seconds before the parent gives up. */
    String watch() { return deadline-family.level().getGameTime()<WEARY_TICKS ? Behaviors.GLASS_WATCH_WEARY : Behaviors.GLASS_WATCH; }

    void start(YukkuriEntity target) {
        var hit=GlassSight.glassBetween(parent,parent.getEyePosition(),target);
        child=target; glass=choosePane(hit.getBlockPos().immutable(),target);
        family.call().stop();
        SurfaceApproach.halt(parent);
        Vec3 stand=GlassSight.stand(parent,target,glass);
        if (stand==null) { farewell("no_glass_stand"); return; }
        var normal=Direction.getNearest(stand.x-glass.getX()-.5,0,stand.z-glass.getZ()-.5);
        opening=parent.level().getBlockState(glass).is(Tags.Blocks.GLASS_PANES) ? PaneOpening.at(parent,glass,normal) : null;
        GameplayLog.event(parent,"family","glass approach child={} block={} stand={}",child.getUUID(),glass,GameplayLog.at(stand));
        run(Phase.APPROACH,new Walk(stand));
    }

    Vec3 childStand(YukkuriEntity target) { return GlassSight.stand(target,parent,glass); }

    /** A ray grazing a corner tile can hit a cell whose far side is the neighbouring wall; use a tile of the same glass layer with a stand on both sides. */
    private BlockPos choosePane(BlockPos hit, YukkuriEntity target) {
        if (usablePane(hit,target)) return hit;
        for (var direction : Direction.Plane.HORIZONTAL) {
            var next=hit.relative(direction);
            if (glassAt(next) && usablePane(next,target)) return next;
        }
        return hit;
    }

    private boolean usablePane(BlockPos pane, YukkuriEntity target) {
        if (GlassSight.stand(parent,target,pane)==null || GlassSight.stand(target,parent,pane)==null) return false;
        return parent.level().getEntitiesOfClass(YukkuriEntity.class, parent.getBoundingBox().inflate(16),
                other -> other != parent && other.isAlive() && other.family().glass().holdsPane(pane)).isEmpty();
    }

    private boolean glassAt(BlockPos at) {
        var state=parent.level().getBlockState(at);
        return state.is(Tags.Blocks.GLASS_BLOCKS)||state.is(Tags.Blocks.GLASS_PANES);
    }

    /** True while this stop owns the search. On an open route the original search takes over. */
    boolean tick(Sight.Line sight) {
        long now=family.level().getGameTime();
        if (phase==Phase.FAREWELL) {
            if (now>=deadline) family.stop();
            return true;
        }
        if (!child.isAlive() || child.isRemoved() || child.level()!=parent.level() || child.isPassenger()) {
            GameplayLog.event(parent,"family","glass child gone child={} block={}",child.getUUID(),glass);
            release();
            return false;
        }
        if (sight==Sight.Line.HIDDEN && phase!=Phase.CROSS) {
            if (++hiddenTicks>=HIDDEN_GRACE_TICKS) {
                GameplayLog.event(parent,"family","glass child unseen child={} block={} ticks={}",child.getUUID(),glass,hiddenTicks);
                release();
                return false;
            }
        } else hiddenTicks=0;
        if (leg!=null) {
            leg.tick();
            if (leg.result()==IntentRunner.Result.RUNNING) return true;
        }
        boolean ended=leg!=null;
        boolean done=ended && leg.result()==IntentRunner.Result.DONE;
        leg=null;
        if (!ended && !panePresent()) {
            GameplayLog.event(parent,"family","glass pane gone child={} block={}",child.getUUID(),glass);
            release();
            return false;
        }
        if (phase!=Phase.CROSS && sight==Sight.Line.CLEAR && parent.life().reachable(child.blockPosition(),false)
                && (phase!=Phase.RAM || !done)) {
            GameplayLog.event(parent,"family","glass route cleared child={} block={}",child.getUUID(),glass);
            release();
            return false;
        }
        if (ended) {
            if (phase==Phase.MEET) { phase=Phase.WAIT; return true; }
            if (!done) {
                if (phase==Phase.RAM) decline();
                else if (phase==Phase.CROSS) { release(); return false; }
                else if (phase==Phase.PRESS) arrive(now);
                else farewell("stand_blocked");
                return true;
            }
            switch (phase) {
                case APPROACH -> {
                    // At its stand with the child just beyond the pane: it squashes its face on the glass once, then calls.
                    var press=GlassPress.toward(parent,child);
                    if (press==null) arrive(now);
                    else run(Phase.PRESS,press);
                }
                case PRESS -> arrive(now);
                case RAM -> {
                    GameplayLog.event(parent,"family","glass pane opened child={} block={}",child.getUUID(),glass);
                    run(Phase.CROSS,new Walk(Vec3.atBottomCenterOf(opening.beyond())));
                }
                case CROSS -> {
                    GameplayLog.event(parent,"family","glass crossed child={} block={}",child.getUUID(),glass);
                    release();
                    return false;
                }
                default -> throw new IllegalStateException("Glass action finished in "+phase);
            }
            return true;
        }
        if (now>=deadline || family.level().isNight()) {
            // Let the last call of the vigil finish its line and gap before the goodbye is said.
            if (now>=deadline && !parent.quiet()) return true;
            farewell(now>=deadline?"vigil_elapsed":"night");
        } else if (childCameToGlass()) {
            // The child's face comes to the glass from its side: the parent leans in, and the two press cheek to cheek with the pane between.
            var press=GlassPress.toward(parent,child);
            if (press!=null) run(Phase.MEET,press);
        } else if (opening!=null && now>=ramAt) {
            // Let the child finish answering, reach its side of the pane and complete its glass press before breaking through.
            if (now<ramAt+120 && !childAtStand()) return true;
            if (childStand(child)!=null && sight!=Sight.Line.HIDDEN) chooseRam();
            else { opening=null; }
        } else {
            family.call().tickGlass(child);
        }
        return true;
    }

    private void arrive(long now) {
        phase=Phase.WAIT;
        var p=parent.life().personality();
        // Project design: 20–70 seconds. Bonds and composure add up to 40 seconds, with up to 10 seconds of individual variation.
        int duration=400+3*p.attachment()+3*p.friendliness()+2*p.selfControl()+parent.getRandom().nextInt(201);
        deadline=now+duration;
        childSettledTicks=0;
        childPressing=false;
        // Leave a speaking turn and an approach for the child. Boldness moves the decision between 10 and 30 seconds.
        ramAt=now+200+4*(100-p.boldness());
        GameplayLog.event(parent,"family","glass vigil started child={} block={} duration={} attachment={} friendliness={} selfControl={}",
                child.getUUID(),glass,duration,p.attachment(),p.friendliness(),p.selfControl());
        family.call().beginGlass(child);
    }

    /** True on the tick the parent sees the child start pressing its face on the glass. */
    private boolean childCameToGlass() {
        boolean before=childPressing;
        childPressing=child.motor().current() instanceof GlassPress;
        return childPressing && !before;
    }

    private boolean panePresent() {
        return glassAt(glass);
    }

    private boolean childAtStand() {
        var at=childStand(child);
        if (at==null) return false;
        var current=child.motor().current();
        if (child.distanceToSqr(at)<=0.0225 && !(current instanceof Walk) && !(current instanceof GlassPress)) {
            return ++childSettledTicks>=2;
        }
        childSettledTicks=0;
        return false;
    }

    private void chooseRam() {
        var permission=Bash.allowed(parent,glass,Bash.Scope.KIN_RESCUE);
        var state=parent.level().getBlockState(glass);
        double chance=Effort.bashChance(parent.life().personality().boldness(),BodyAbility.bashPower(parent),
                state.getDestroySpeed(parent.level(),glass));
        boolean chosen=permission.ok() && parent.getRandom().nextDouble()<chance;
        GameplayLog.event(parent,"family","glass pane choice child={} block={} chosen={} chance={} reason={}",
                child.getUUID(),glass,chosen,chance,permission.detail());
        if (!chosen) { opening=null; return; }
        family.call().stop();
        parent.speak("glass_ram");
        run(Phase.RAM,Walk.stand(opening.stand(),1),new Face(Bash.squareYaw(parent,glass)),
                new Bash(glass,new Bash.Damage(0,0),parent.getId(),Bash.Scope.KIN_RESCUE));
    }

    /** Starts one stretch of body work; a refusal at its first action is read exactly as that stretch failing. */
    private void run(Phase next,Action... moves) {
        phase=next;
        leg=new IntentRunner(parent,new Leg("vigil_"+next.name().toLowerCase(java.util.Locale.ROOT),family.level().getGameTime()+600,moves),Behaviors.WAIT_CHILD);
        leg.start();
    }

    private void decline() {
        GameplayLog.event(parent,"family","glass pane declined child={} block={}",child.getUUID(),glass);
        opening=null; phase=Phase.WAIT;
    }

    private void farewell(String reason) {
        family.call().stop();
        phase=Phase.FAREWELL; farewellReason=reason;
        int length=EcologyPresentation.duration(Behaviors.GLASS_FAREWELL);
        deadline=family.level().getGameTime()+length;
        // Never play a sad farewell while fleeing in panic.
        if (!reason.equals("danger") && !parent.isPanicking()) Performances.play(parent, "sad.glass_farewell", Facts.of(""));
        // "Can't get through now" is the giving-up of a wait; pulled away by panic, a need or another task she says nothing of it.
        boolean pulledAway=reason.equals("danger")||reason.equals("urgent_need")||reason.equals("interrupted");
        boolean spoken=!pulledAway&&parent.speak("give_up_search");
        GameplayLog.event(parent,"family","glass farewell child={} block={} reason={} spoken={}",child.getUUID(),glass,reason,spoken);
    }

    void stop() {
        if (!active()) return;
        if (child.isAlive() && parent.isAlive() && !parent.hasLineOfSight(child) && phase!=Phase.CROSS) {
            if (phase!=Phase.FAREWELL) farewell(parent.isPanicking()?"danger":parent.life().hasUrgentNeed()?"urgent_need":"interrupted");
            family.dismissAtGlass(child,farewellReason);
        }
        release();
    }

    private void release() {
        if (leg!=null) leg.stop("glass_vigil_ended");
        family.call().stop();
        child=null; leg=null; opening=null; hiddenTicks=0;
    }
}
