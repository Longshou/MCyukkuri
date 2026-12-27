package io.github.longshou.mcyukkuri.social;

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
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.LearnedFear;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/** Kin make one bounded approach to the actual hook and free it by contact: an urgent offer of this body's Drive, executed here. */
public final class HookRescueGoal extends DriveGoal {
    // The scan repeats inside the 10 ticks the struck child keeps hurtTime and well before a startled parent has run out of RANGE.
    private static final int RANGE=8, WARNING_TICKS=20, BUDGET=600, SCAN_TICKS=5;
    private final YukkuriEntity helper;
    private YukkuriEntity target;
    private UUID wound;
    private Vec3 contact, stand;
    private int ticks, contactTicks;
    private String result;

    public HookRescueGoal(YukkuriEntity helper) {
        super(helper);
        this.helper=helper;
        setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));
    }

    private boolean available() {
        var body=helper.body();
        return LearnedFear.eligible(helper) && helper.childhood().canLiveIndependently() && !helper.isLeashed()
                && !helper.isPanicking() && !helper.isOnFire() && !helper.life().hasUrgentNeed()
                && !helper.operations().active() && !helper.family().birthDuty() && !helper.family().laboring()
                && helper.family().brood()==null && !helper.pet().busy() && helper.life().mealTicks()==0
                && !helper.isVehicle() && !helper.isCommandPlaying()
                && body.wound()==0 && body.burns()==0 && body.mold()==0
                && helper.component(YukkuriComponents.MOUTH).purpose()==null;
    }

    /** A hooked kin this body would answer. */
    private record Hooked(YukkuriEntity kin, UUID wound) {}
    private Hooked found, noted;
    private long scannedAt = Long.MIN_VALUE / 2;

    /** Pure: whether an answered rescue is due now (the threat reaction and the wheel wait give way to it); writes nothing but the scan memo. */
    public boolean due() {
        return available() && candidate() != null;
    }

    @Override protected boolean eligible() { return available(); }

    @Override protected List<Desire> wants() {
        // The rescue under way stays on offer while its kin is still hooked, whether or not the scan still finds it.
        var held=helper.drive().held();
        if(held!=null&&held.executor()==this)return List.of(held.desire());
        var hooked=candidate();
        return hooked==null?List.of():List.of(offer(hooked));
    }

    /** One hooked kin is one choice; a failed attempt refuses it until the wound is another. */
    private Desire offer(Hooked hooked) {
        var kin=hooked.kin();
        var wound=hooked.wound();
        // Freeing a kin physically pinned on a hook outranks shouting at or pleading with the bystander (kin:witness / kin:protect at 85).
        return Desire.offer("danger","hook_rescue",kin.getUUID(),90,helper.distanceTo(kin),Tier.URGENT,
                ()->List.of(kin.getUUID(),wound),()->"hook rescue kin="+kin.getUUID());
    }

    private boolean open(Hooked hooked) {
        var offer=offer(hooked);
        return !helper.drive().refused(offer.key(),offer.world());
    }

    private Hooked candidate() {
        // The hook it has made out stays answered beyond the scan range (a startled parent runs on while the struck child's hurt time runs out).
        if(hooked(noted)&&seesKin(noted.kin())&&willing(noted.kin())&&open(noted))return noted;
        long now=helper.level().getGameTime();
        if(now-scannedAt>=SCAN_TICKS){scannedAt=now;found=scan();}
        else if(found!=null&&!(hooked(found)&&open(found)))found=null;
        return found;
    }

    private static boolean hooked(Hooked hooked) {
        return hooked!=null&&hooked.kin().isAlive()&&hooked.wound().equals(hooked.kin().operations().hookWound());
    }

    private boolean sameHook() {
        return target!=null && target.isAlive() && target.level()==helper.level()
                && wound.equals(target.operations().hookWound());
    }

    private boolean seesKin(YukkuriEntity kin) {
        return kin.subspecies().kind().aquatic()==helper.subspecies().kind().aquatic()
                && helper.hasLineOfSight(kin) && helper.life().canRecognize(kin)
                && (Bonds.directParentChild(helper,kin)||Bonds.eitherMate(helper,kin));
    }

    /** The nearest willing hooked kin in sight that this body has not already tried for this wound. */
    private Hooked scan() {
        double nearest=RANGE*RANGE,nearestReady=nearest;
        Hooked ready=null;
        var nearby=helper.level().getEntitiesOfClass(YukkuriEntity.class,helper.getBoundingBox().inflate(RANGE),
                kin->kin.operations().hookWound()!=null);
        for(var kin:nearby){
            var candidate=kin.operations().hookWound();
            double distance=helper.distanceToSqr(kin);
            if(kin==helper||distance>RANGE*RANGE||!kin.isAlive()||!seesKin(kin))continue;
            var hooked=new Hooked(kin,candidate);
            if(!open(hooked))continue;
            if(distance<=nearest){nearest=distance;noted=hooked;}
            // An unwilling kin nearer by does not hide a willing one farther off.
            if(distance<=nearestReady&&willing(kin)){nearestReady=distance;ready=hooked;}
        }
        return ready;
    }

    private boolean willing(YukkuriEntity kin) {
        var threat=helper.status().reactions().threat();
        var operator=kin.operations().loadedOperator();
        var danger=threat.evidence();
        if(operator==null||kin.hurtTime>0||helper.hurtTime>0||threat.holdingStance()
                ||threat.seesThreat()||danger!=null&&!danger.id().equals(operator.getUUID()))return false;
        var personality=helper.life().personality();
        var temperament=personality.temperament();
        int fear=personality.fear(operator.getUUID());
        double drive=(temperament.caring()+temperament.attached())*.5;
        // Judge both ends of the approach. Stepping away alone cannot make a guard at the hook less threatening.
        double distance=Math.min(helper.distanceTo(operator),kin.distanceTo(operator));
        double proximity=1-SocialDisposition.ramp(distance,1,personality.threatDistance(fear));
        double pressure=proximity*(.5+.5*SocialDisposition.ramp(fear,0,65));
        return drive>pressure;
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var hooked=candidate();
        if(hooked==null||!hooked.kin().getUUID().equals(offer.desire().target()))return false;
        target=hooked.kin();wound=hooked.wound();
        ticks=contactTicks=0;result=null;contact=stand=null;
        Performances.play(helper, "fear.hook_rescue", Facts.of("hook_rescue_start"));
        var personality=helper.life().personality();
        GameplayLog.event(helper,"social","hook rescue cue target={} wound={} fear={} attachment={} boldness={} friendliness={}",
                target.getUUID(),wound,personality.fear(target.operations().operator()),personality.attachment(),
                personality.boldness(),personality.friendliness());
        return true;
    }

    @Override public boolean stillValid() {
        return ticks<BUDGET&&result==null&&available()&&sameHook()&&willing(target);
    }

    @Override public ExecutorGate.Step advance() {
        step();
        if(result==null&&ticks>=BUDGET)result="timeout";
        if(result==null)return ExecutorGate.Step.RUNNING;
        return result.equals("released")||result.equals("hook_gone")?ExecutorGate.Step.DONE:ExecutorGate.Step.FAILED;
    }

    private void step() {
        var point=target.operations().hookContact();
        if(point==null){result="hook_gone";return;}
        helper.getLookControl().setLookAt(point.x,point.y,point.z);
        if(++ticks<WARNING_TICKS||result!=null)return;
        if(contact==null||contact.distanceToSqr(point)>.04){
            contact=point;
            contactTicks=0;
            double distance=helper.getBbWidth()*.5+ContactGeometry.GRAB_MARGIN*.5;
            var ground=new Vec3(point.x,helper.getY(),point.z);
            stand=SurfaceApproach.beside(helper,ground,distance,target,
                    at->ContactGeometry.mouthReachesPoint(helper,at,SurfaceApproach.yaw(at,point),point));
            if(stand==null){
                // Even with a high hook, the helper can walk to its foot and visibly try from below.
                double clearance=(helper.getBbWidth()+target.getBbWidth())*.5+ContactGeometry.GRAB_MARGIN;
                var below=new Vec3(target.getX(),helper.getY(),target.getZ());
                stand=SurfaceApproach.beside(helper,below,clearance,target,at->true);
                if(stand==null){result="blocked";return;}
            }
        }
        var move=SurfaceApproach.walkResult(helper,stand,target,1.1);
        if(move==SurfaceApproach.Result.BLOCKED){result="blocked";return;}
        // The walk layer asks for an exact stand (.02); a body that has dithered to within a fifth of a block of it is at the hook.
        if(move!=SurfaceApproach.Result.ARRIVED){
            if(helper.position().subtract(stand).horizontalDistanceSqr()>.04)return;
            SurfaceApproach.stopWalking(helper);
        }
        Motor.face(helper,SurfaceApproach.yaw(helper.position(),point));
        if(++contactTicks==1){
            Performances.play(helper, "fear.hook_rescue_contact", Facts.of(""));
            GameplayLog.event(helper,"social","hook rescue attempt target={} wound={} stand={} hook={}",
                    target.getUUID(),wound,GameplayLog.at(stand),GameplayLog.at(point));
        }
        if(contactTicks<WARNING_TICKS)return;
        if(target.operations().releaseHook(helper,wound))result="released";
        else{
            Performances.play(helper, "fear.hook_rescue", Facts.of(""));
            result="no_reach";
        }
    }

    @Override public void end(String reason) {
        GameplayLog.event(helper,"social","hook rescue end target={} wound={} result={} ticks={}",
                target.getUUID(),wound,result==null?"interrupted":result,ticks);
        SurfaceApproach.halt(helper);
        target=null;wound=null;stand=null;contact=null;
    }
}
