package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Beat;
import io.github.longshou.mcyukkuri.intent.Choreography;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.HostIntent;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Rendezvous;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.NestResting;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Gesture;
import io.github.longshou.mcyukkuri.motor.action.PlaceProp;
import io.github.longshou.mcyukkuri.motor.action.TakeProp;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * The bound part of a birth, conducted by the mother's {@link FamilyLife} once labour is near enough to set the catch hat down
 * (or at term / ripe fruit when there is no hat to place). Site seeking, catcher recruitment and pre-labour waits are self-driven
 * offers in {@link FamilyLife}; this choreography binds only placement, exit clearance, delivery and postpartum recovery (the hat
 * chore takes the catch hat and its young over afterwards).
 */
final class LiveBirth extends Choreography {
    static final String MOTHER="mother", CATCHER="catcher";
    /** The catcher notices this early; the hat may come down up to CATCH_WAIT past term; the last NEST_GRACE ticks need the site. */
    static final int APPROACH_LEAD=1200, CATCH_WAIT=600, NEST_GRACE=400, PAUSE=100;
    /** How near the outlet's child must be to the receiver's aim for the outlet to be aimed at it (blocks). */
    private static final double NEST_REACH=.8;
    /** At the hat's maximum aim distance this leaves less than 3 mm of lateral error at contact. */
    private static final double CATCH_YAW=.1;
    /** How far from the hat's middle an attendant can stand and still watch the brim (blocks). */
    private static final double WATCH_REACH=1.5;
    /** How far an onlooker's stand keeps from her outlet, the catcher and the catch hat (blocks): a newborn's box plus a body's margin. */
    private static final double ONLOOKER_CLEAR=1.9;
    /** Her turns from facing the catcher a meeting site tries, in sixteenths, the least first (her stand and the catcher's
     *  outside the brim may need more room than one eighth leaves beside a wall or a tree). */
    private static final float[] TURNS={0,22.5f,-22.5f,45,-45,67.5f,-67.5f,90,-90,112.5f,-112.5f,135,-135,157.5f,-157.5f,180};
    /** Holds of a push that pass with the mother's own state: its time waits for her. A blocked outlet or lost ground keeps running
     *  out of time, so the birth can turn to another exit. */
    private static final Set<String> MOTHER_HOLDS=Set.of("mother_not_ready","mother_moving");
    private static final Set<String> LABOUR=Set.of("exit","exit_any","push"),
            STEM_LABOUR=Set.of("stem_site","drop");
    /** Where the newborns are meant to come down ({@code Receiver}); a placed hat's host is set once it is down. */
    sealed interface Receiver permits PlacedHat, Cabin, Nest, Ground { default String kind(){return getClass().getSimpleName();} }
    record PlacedHat(UUID host) implements Receiver {}
    record Cabin(UUID host) implements Receiver {}
    record Nest() implements Receiver {}
    record Ground() implements Receiver {}
    /** A newborn's real landing, greeted by its father and siblings from their own ticks. */
    record Welcome(UUID baby, long tick) {}
    /** A mother's pre-labour destination (yaw is NaN when no specific facing is needed). */
    record SiteTarget(Vec3 at, float yaw, String kind) {}

    private final FamilyLife o;
    private final UUID broodId;
    private final boolean live;
    // The receiver, outlet flags and qualified exit are saved; searches are rebuilt from the world.
    private Receiver receiver=new Ground();
    private Rendezvous.Site placeSite;
    private long windowEnd;
    /** Once widened for this child, a miss is allowed; the outlet still needs dry ground and body clearance. */
    private boolean unprotected,forced;
    private int pushing,welcomed;
    private Welcome welcome;
    /** One child's qualified stand/aim in the receiver's frame, and facing relative to its yaw; never a reserved seat. */
    private record Exit(int child,UUID hat,float yaw,Vec3 aim,int ticks) {}
    private Exit exit;
    private List<Exit> choices;
    private List<Vec3> receiverPoints;
    private long exitUntil,qualificationTick=-1;
    private boolean qualification;
    private int qualificationMisses;
    private final BirthMotion motion = new BirthMotion();
    private String hold="";
    /** How near a mate stands that looks forward with her (blocks). */
    private static final double NEAR_MATE=5;
    /** From when on, before the first one lets go, a parent cannot hold its feeling back (ticks). */
    private static final int SOON=40;
    private String motherBeat="",mateBeat="";
    private String rejection="";
    LiveBirth(FamilyLife o,UUID broodId,boolean live,String start){super(live?"live_birth":"stem_birth",start);this.o=o;this.broodId=broodId;this.live=live;}
    /** Casts the bound birth beat: placement (when a catcher still has a hat to put down), else delivery directly. */
    static LiveBirth cast(FamilyLife o,FamilyData.Brood brood,YukkuriEntity catcher,String startBeat,Receiver initialReceiver){
        boolean live=brood.kind==FamilyData.BirthKind.LIVE;
        var birth=new LiveBirth(o,brood.id,live,startBeat);
        birth.bind(MOTHER,o.entity().getUUID());
        birth.receiver=initialReceiver;
        if(catcher!=null&&!(initialReceiver instanceof Cabin)){
            var hat=PlacedHatEntity.find(catcher);boolean boat=hat!=null&&!hat.catches();
            if(!boat){
                birth.bind(CATCHER,catcher.getUUID());
                if("place".equals(startBeat)&&catcher!=o.entity()){
                    birth.placeSite=catcher.family().catchSite(o.entity());
                    if(birth.placeSite==null)birth.placeSite=findMeetingSite(o.entity(),catcher,brood,live,true);
                }
            }
        }
        return birth;
    }
    /** True when this catcher has a usable hat to set down (not out as a boat, and a mother in her own large nest uses the nest). */
    static boolean needsPlaceHat(YukkuriEntity mother,YukkuriEntity catcher){
        if(catcher==null)return false;
        var hat=PlacedHatEntity.find(catcher);
        if(hat!=null)return false;
        return HatProp.usable(catcher)&&!(catcher==mother&&FamilyNest.large(mother));
    }
    /** A usable catching hat already set down by this catcher. */
    static PlacedHatEntity placedHatOf(YukkuriEntity catcher){
        if(catcher==null)return null;
        var hat=PlacedHatEntity.find(catcher);
        return hat!=null&&hat.catches()?hat:null;
    }
    /** How many ticks before term (or ripe stem) the hat placement clip should start so it lands right on time. */
    static int placeLead(YukkuriEntity catcher,boolean self,boolean live){
        int release=new PlaceProp(new HatProp(catcher,self),catcher.position(),0).releaseTicks();
        return (live?0:200)+release;
    }
    UUID broodId(){return broodId;}
    /** A Marisa father near enough to notice (with his hat, or without one only to cheer), else a hatted Marisa mother herself. */
    static YukkuriEntity catcher(YukkuriEntity mother,FamilyData.Brood brood){
        if(brood.father!=null&&mother.level() instanceof ServerLevel level&&level.getEntity(brood.father) instanceof YukkuriEntity father
                &&father.isAlive()&&!father.isPassenger()&&father.getVariant()==YukkuriVariant.MARISA
                &&father.distanceToSqr(mother)<ROLE_RADIUS*ROLE_RADIUS&&father.life().canRecognize(mother))return father;
        return HatProp.usable(mother)?mother:null;
    }
    @Override protected Map<String,Beat> table(){
        var t=new HashMap<String,Beat>();
        t.put("place",new Beat.Perform(Beat.roles(CATCHER,this::placeHat,MOTHER,this::turnForPlace),()->Math.max(40,window()),"placed","nocatch"));
        t.put("placed",new Beat.Branch(this::placed));
        t.put("nocatch",new Beat.Branch(r->nocatch("placement_timeout")));
        if(live){
            t.put("exit",new Beat.Perform(Beat.roles(MOTHER,()->new Deliver(false),CATCHER,this::attend),()->(int)Math.max(1,exitUntil-now()),"turned","exit_any"));
            t.put("exit_any",new Beat.Perform(Beat.roles(MOTHER,()->new Deliver(true),CATCHER,this::attend),()->1200,"turned_any","force"));
            t.put("turned",new Beat.Branch(r->r.done()?"push":now()<exitUntil?"exit":"exit_any"));
            t.put("turned_any",new Beat.Branch(r->r.done()?"push":interrupted(r)?"exit_any":"force"));
            // The receiver's safety window expired; labour still needs dry ground and a clear outlet.
            t.put("force",new Beat.Branch(r->{
                if(!o.deliveryGrounded())return "exit_any";
                if(!LiveBirthGeometry.clear(o.entity(),pushing,o.entity().yBodyRot)){
                    FamilyData.get(o.level()).cancel(brood(),o.entity(),"no_clear_birth_exit");return null;
                }
                forced=true;GameplayLog.event(o.entity(),"family","birth forced reason={} child={}",hold.isEmpty()?"no_safe_exit":hold,pushing);return "push";
            }));
            t.put("push",new Beat.Await(Beat.roles(MOTHER,null,CATCHER,this::attend),()->brood()==null||brood().children.get(pushing).born,this::pushTicks,"pushed","pushed"));
            t.put("pushed",new Beat.Branch(r->{
                if(brood()==null||brood().unborn()==0)return "linger";
                // Only a physically obstructed outlet (a body or headwear where the child must lie), held from the labour on, reaches here;
                // a missing cloth landing is no hold: that birth is launched anyway and the landing decides where it comes down.
                if(receiver instanceof Cabin){
                    if(brood().children.get(pushing).born)return "push";
                    FamilyData.get(o.level()).cancel(brood(),o.entity(),"no_clear_birth_exit");return null;
                }
                return brood().children.get(pushing).born?"exit":"force";
            }));
            t.put("linger",new Beat.Present(Beat.roles(MOTHER,null,CATCHER,this::attend),Behaviors.POSTPARTUM,LiveBirthGeometry.RECOVERY,null));
        }else{
            t.put("stem_site",new Beat.Perform(Beat.roles(MOTHER,this::stemSite,CATCHER,this::attend),
                    ()->NEST_GRACE,"drop","drop"));
            t.put("drop",new Beat.Await(Beat.roles(MOTHER,null,CATCHER,this::attend),()->brood()==null||brood().complete(),()->toTerm()+1240,"linger","drop"));
            t.put("linger",new Beat.Present(Beat.roles(MOTHER,null,CATCHER,this::attend),"",120,null));
        }
        return t;
    }

    @Override protected void entered(String beat){
        var c=catcher();
        switch(beat){
            case "place" -> BirthStaging.caption(c,self()?"母油自己摘下帽子（hat_off_self）":"接生者走到出口前方，用辫子摘下自己的帽子（hat_off）");
            case "exit","exit_any","push" -> {
                int next=firstUnborn();
                if(next!=pushing){unprotected=false;forced=false;}
                boolean widening=beat.equals("exit_any")&&!unprotected;
                unprotected|=beat.equals("exit_any");
                if(next!=pushing||exitUntil==0){choices=null;receiverPoints=null;exitUntil=now()+NEST_GRACE;qualificationTick=-1;qualificationMisses=0;}
                if(exit!=null&&exit.child()!=next)exit=null;
                if(widening){exit=null;choices=null;}
                if(beat.equals("exit_any"))rejection="";
                pushing=next;
                deliveryReadout("transition",beat);
            }
            default -> {}
        }
    }
    /** The labour clock for live gestation and pushes, or the release of ripe stem fruit. */
    @Override protected void conductData(long now){
        var b=brood();
        while(b!=null&&welcomed<b.children.size()&&b.children.get(welcomed).born&&b.children.get(welcomed).landed){
            // Each born child that has really landed is greeted once, from its landing on.
            // One that sleeps on after it came down is greeted when it wakes.
            var child=b.children.get(welcomed++);welcome=new Welcome(child.id,now+(o.level().getEntity(child.id) instanceof YukkuriEntity kit?kit.family().sleepsOn():0));
            if(!"GROUND".equals(child.landing)&&!"WATER".equals(child.landing))BirthStaging.caption(o.entity(),"HAT".equals(child.landing)?"新生儿落进帽中，被稳稳接住":"新生儿落在地面（这一胎没有放帽）");
        }
        if(b==null||b.cancelled){if("place".equals(beat())||attending())jump(null,"brood_gone");return;}
        if(b.complete())return;
        String before=hold;hold=advance(b);
        if("push".equals(beat())&&MOTHER_HOLDS.contains(hold))pauseBeat();
        // A completed brood no longer has the outlet to read: a held release (outlet_blocked) resumes here on the tick the last child ships.
        if(b.complete())return;
        if(!hold.equals(before))deliveryReadout(hold.isEmpty()?"resumed":beat().startsWith("exit")?"exit_wait":beat().equals("push")
                ?b.elapsed-b.duration>LiveBirthGeometry.emergenceStart(pushing)?"mid_push_hold":"push_hold":"preparation_wait",hold);
    }
    /** The mother under her ripe fruit, and her mate when it stands by and sees it, look forward to the child, each in its own way. */
    private void awaitFruit(FamilyData.Brood b){
        var m=o.entity();boolean falling=b.unborn()<b.children.size(),soon=b.elapsed>=b.duration-SOON;
        motherBeat=BirthAttendance.lookForward(m,motherBeat,soon,falling);
        if(b.father!=null&&o.level().getEntity(b.father) instanceof YukkuriEntity mate&&mate.isAlive()&&mate.distanceToSqr(m)<NEAR_MATE*NEAR_MATE
                &&!mate.life().isSleeping()&&mate.hasLineOfSight(m)){
            mateBeat=BirthAttendance.lookForward(mate,mateBeat,soon,falling);
            if("joy.birth_await".equals(mate.reactionEntry())&&mate.getNavigation().isDone())mate.getLookControl().setLookAt(m.getX(),m.getEyeY()+m.getBbHeight(),m.getZ(),10,10);
        }
    }
    private String advance(FamilyData.Brood b){
        // Read the host's authoritative spot in blocks: vanilla refreshes her world position after her own tick.
        var m=o.entity();Vec3 sample=m.position();
        if(m.getVehicle() instanceof SurfaceHost host)
            sample=host.riders().contains(m.getUUID())?host.riders().local(m.getUUID()).scale(host.frame().unit()):null;
        double moved=motion.sample(m.getVehicle(),sample==null?null:new Vec(sample.x,sample.y,sample.z));
        if(!live){
            if(b.incidentSource==null&&b.elapsed>b.duration+StemDrop.HEAVY)awaitFruit(b);
            if(b.elapsed>=b.duration-200&&"place".equals(beat()))return "waiting_for_catcher";
            if(b.elapsed<b.duration||!"drop".equals(beat()))return "";
            if(!o.readyForStemDrop())return "mother_not_ready";
            for(int i=0;i<b.children.size();i++){
                var child=b.children.get(i);
                if(child.born||b.elapsed<b.duration+StemDrop.release(i))continue;
                var at=FamilyGeometry.toWorld(m,ripeFruit(m,b,i,point->LiveBirthGeometry.carried(m,point)));
                // A blocked attachment delays the birth; it never spawns through the ceiling or into a wall.
                if(FamilyData.get(o.level()).birth(b,i,o.level(),at,placedHat(),null)!=null){
                    if(b.incidentSource==null){if(b.unborn()==0){if("joy.birth_await".equals(m.reactionEntry()))m.cancelReaction();Performances.play(m,"joy.birth_done",Facts.of(""));}} // until the last one is out she looks forward to the next
                    else Performances.play(m, "sad.birth_attachment_delayed", Facts.of("")); // the child is already out: "about to give birth" is over
                }
            }
            // One lets go after the other, from when the mother can release ripe fruit.
            if(!b.complete()&&b.elapsed<b.duration+StemDrop.release(b.children.size()-1)){
                b.elapsed++;FamilyData.get(o.level()).setDirty();
            }
            return "";
        }
        if(b.elapsed<b.duration)return o.gestate(b,true);
        // She gets her breath back between two children on the same clock: only the next one's strain waits for its way out.
        if(!"push".equals(beat())&&pushing>0&&b.elapsed-b.duration<LiveBirthGeometry.cycleStart(pushing))labour(b);
        if(!"push".equals(beat()))return "place".equals(beat())?"waiting_for_catcher":beat().startsWith("exit")?rejection.isEmpty()?"turning_to_exit":rejection:"";
        if(!o.deliverySupported())return "must_go_ashore";
        if(!o.readyForDelivery())return "mother_not_ready";
        if(moved>.0004&&!(receiver instanceof Cabin))return "mother_moving";
        int delivery=b.elapsed-b.duration;
        boolean visible=delivery>LiveBirthGeometry.emergenceStart(pushing);
        var cabin=cabin();
        var hat=cabin==null?placedHat():cabin.hat();
        if(!o.deliveryClear(b,pushing))return "outlet_blocked";
        if(!o.bellyRoom(b))return "no_room_for_belly";
        // Replanning is permitted before the child is visible. Once emerging, retain this aim and the real risk of lost room.
        boolean aimedCatch=cabin==null&&hat!=null&&!unprotected&&!forced;
        if(aimedCatch&&!visible){
            if(!catcherReady(hat)){
                if(now()>=exitUntil)jump("exit_any","catcher_unavailable");
                return "waiting_for_catcher_stand";
            }
            if(exit==null||!qualified(hat)&&qualificationMisses>=3){
                discardExit("nominal_exit_lost");jump(now()<exitUntil?"exit":"exit_any","nominal_exit_lost");return "nominal_exit_lost";
            }
        }
        if(delivery<LiveBirthGeometry.birthTick(pushing)){
            labour(b);delivery++;
        }
        if(delivery<LiveBirthGeometry.birthTick(pushing))return "";
        var data=FamilyData.get(o.level());var at=cabin==null?LiveBirthGeometry.position(m,pushing):cabin.exit(pushing);
        if(hat!=null&&(unprotected||forced)&&exit==null)riskyExit(hat,m.yBodyRot);
        var nominal=cabin!=null?cabin.launch(b,pushing):hat!=null&&exit!=null?(unprotected||forced?BirthLaunch.risky(at,hat.frame().toWorld(exit.aim()),m.yBodyRot)
                :BirthLaunch.forward(at,hat.frame().toWorld(exit.aim()),m.yBodyRot,exit.ticks())):null;
        if(nominal==null&&(exit!=null||!unprotected&&!forced&&receiver instanceof PlacedHat))GameplayLog.limited(m,"family","birth_lost_aim",200,
                "birth lost aim reason={} delivery={} phase=emerging host={}",hat==null?"host_missing":exit==null?"exit_missing":"behind",delivery,hat==null?null:hat.getUUID());
        if(nominal==null)hat=null;
        // Failed entity insertion pauses at this child's release, never running into the next child's clock.
        var child=data.birth(b,pushing,o.level(),at,hat,nominal,aimedCatch&&hat!=null&&exit!=null&&qualified(hat));
        if(child==null)return data.birthBlock(b);
        if(cabin!=null&&nominal!=null)GameplayLog.event(m,"family","hat birth exit index={} labour={} animation={} exit_marker={} land_marker={} flight_ticks={} start={} aim={} velocity={}",
                pushing,delivery,LiveBirthGeometry.animationTick(delivery),ClipMarkers.of(cabin.clip()).markers().get("exit"),
                ClipMarkers.of(cabin.clip()).markers().get("land"),nominal.ticks(),at,nominal.aim(),nominal.velocity());
        else if(cabin!=null)GameplayLog.event(m,"family","hat birth exit index={} labour={} animation={} nominal=null",
                pushing,delivery,LiveBirthGeometry.animationTick(delivery));
        deliveryReadout("release","spawned",hat);
        BirthStaging.emerge(m,child.position());
        if(b.complete())o.delivered(b);
        return "";
    }
    /** One tick of her labour. */
    private void labour(FamilyData.Brood b){
        b.elapsed++;if(b.elapsed%200==0)o.entity().life().spendNutrition(1);FamilyData.get(o.level()).setDirty();
        labourBeats(o.entity(),b.elapsed-b.duration);
    }
    /** Labour signs in the lead-in and soft sounds at the pushes (project original), each on one clock tick; her faces are those of the clip. */
    private static void labourBeats(YukkuriEntity m,int delivery){
        int prep=LiveBirthGeometry.PREPARATION;
        if(delivery<prep){
            // Restless and nervous: beads of sweat, then she settles into place.
            if(delivery%30==12)BirthStaging.sweat(m);if(delivery==prep-4)BirthStaging.settle(m);
            return;
        }
        int index=LiveBirthGeometry.cycleIndex(delivery),strain=LiveBirthGeometry.strain(index),cycle=(int)LiveBirthGeometry.cycleTick(delivery);
        if(cycle==strain+8)BirthStaging.push(m,.9f);
        if(cycle==strain+46)BirthStaging.push(m,.8f);
        if(cycle==strain+LiveBirthGeometry.EMERGENCE+10&&index>0)BirthStaging.sweat(m);
    }
    private void deliveryReadout(String stage,String reason){
        deliveryReadout(stage,reason,null);
    }
    private void deliveryReadout(String stage,String reason,PlacedHatEntity launchHat){
        var b=brood();if(b==null||!live)return;
        int suppressed = GameplayLog.admit(o.entity(), "family", "birth."+stage+"."+reason, 200);
        if (suppressed < 0) return;
        int delivery=b.elapsed-b.duration;var cabin=cabin();var hat=cabin==null?placedHat():cabin.hat();
        var out=cabin==null?LiveBirthGeometry.position(o.entity(),pushing):cabin.exit(pushing);
        GameplayLog.limitedEvent(o.entity(),"family",suppressed,
                "birth delivery stage={} reason={} rejection={} beat={} child={} delivery={} phase={} host={} outlet={} aim={} launchHat={} forced={} unprotected={}",
                stage,reason,rejection,beat(),pushing,delivery,delivery<LiveBirthGeometry.emergenceStart(pushing)?"before_emergence":"emerging",
                hat==null?null:hat.getUUID(),hat==null?out:hat.frame().toLocal(out),exit==null?null:exit.aim(),launchHat==null?null:launchHat.getUUID(),forced,unprotected);
    }

    /** No hat this time (no site, no catcher, the window ran out, the hat would not go down): the nest she is in, or the ground. */
    private String nocatch(String why){
        // A hat the catcher has already set down still catches, whatever ended the meeting.
        var hat=catcherHat();var b=brood();
        receiver=hat!=null?new PlacedHat(hat.getUUID()):FamilyNest.largeCentre(o.entity())!=null?new Nest():new Ground();
        GameplayLog.event(o.entity(),"family","catch window closed brood={} reason={} receiver={}",b==null?null:b.id,why,receiver.kind());
        if(hat==null&&!why.startsWith("place_"))BirthStaging.caption(o.entity(),"这一胎没有接生帽，改为无垫分娩（"+why+"）");
        return live?"exit":"stem_site";
    }
    private String placed(Report r){
        var c=catcher();var hat=catcherHat();var b=brood();
        if(interrupted(r)&&hat==null&&toTerm()>0)return null; // interrupted before labour: hand back to pre-labour self-drive
        if(hat==null||b==null){BirthStaging.caption(c,"帽子没能放下（落点不可用），这次改为无垫分娩");return nocatch("place_"+r.detail());}
        receiver=new PlacedHat(hat.getUUID());
        GameplayLog.event(c,"family","catch hat placed brood={} hat={} mother={} kind={} at={} yaw={} motherAt={}",b.id,hat.getUUID(),o.entity().getUUID(),b.kind,
                hat.position(),String.format(Locale.ROOT,"%.1f",hat.getYRot()),o.entity().position());
        BirthStaging.caption(c,"帽子已翻面放在出口前（帽子离开了头顶，成为真实的帽实体），接生者扶住帽沿等待");
        return live?"exit":"stem_site";
    }
    /** A catcher lost before the hat is down means no catch; during the labour the hat stays the receiver; after recovery it ends. */
    @Override protected String onRoleLost(String role){return MOTHER.equals(role)?null:"place".equals(beat())?nocatch("catcher_lost"):attending()||"linger".equals(beat())?beat():null;}
    @Override protected void saveData(CompoundTag tag){
        var saved=new CompoundTag();saved.putString("Kind",receiver.kind());
        var host=receiver instanceof PlacedHat p?p.host():receiver instanceof Cabin c?c.host():null;
        if(host!=null)saved.putUUID("Host",host);tag.put("Receiver",saved);
        if(unprotected)tag.putBoolean("Unprotected",true);
        if(forced)tag.putBoolean("Forced",true);
        if(exit!=null){
            var e=new CompoundTag();e.putInt("Child",exit.child());e.putUUID("Hat",exit.hat());e.putFloat("Yaw",exit.yaw());e.putInt("Ticks",exit.ticks());
            e.putDouble("AimX",exit.aim().x);e.putDouble("AimY",exit.aim().y);e.putDouble("AimZ",exit.aim().z);tag.put("Exit",e);
        }
        var b=brood();if(b!=null)tag.putInt("Born",b.children.size()-b.unborn()); // a readout of the ledger, never read back
    }
    @Override protected void loadData(CompoundTag tag){
        var saved=tag.getCompound("Receiver");String kind=saved.getString("Kind");
        receiver=kind.equals("Cabin")?new Cabin(saved.getUUID("Host")):kind.equals("PlacedHat")?new PlacedHat(saved.hasUUID("Host")?saved.getUUID("Host"):null):kind.equals("Nest")?new Nest():new Ground();
        unprotected=tag.getBoolean("Unprotected");forced=tag.getBoolean("Forced");
        if(tag.contains("Exit")){
            var e=tag.getCompound("Exit");exit=new Exit(e.getInt("Child"),e.getUUID("Hat"),
                    e.getFloat("Yaw"),new Vec3(e.getDouble("AimX"),e.getDouble("AimY"),e.getDouble("AimZ")),e.getInt("Ticks"));
        }
        pushing=firstUnborn();
        // The landings already greeted are the ledger's landed children: nobody is greeted twice after a reload.
        var b=brood();
        while(b!=null&&welcomed<b.children.size()&&b.children.get(welcomed).born&&b.children.get(welcomed).landed)welcomed++;
    }

    /** The mother's pre-labour place for the term: out of the nest for a helper or a one-body cushion, into her large nest, or home.
     *  Pure when {@code log} is false (used by offers()). */
    static SiteTarget motherSite(FamilyLife o,FamilyData.Brood brood,boolean live,YukkuriEntity catcher,boolean log){
        var m=o.entity();var care=FamilyNest.care(m);var shelter=m.habitat().shelter();
        BlockPos bed=care!=null?care.getBlockPos():shelter!=null?shelter.bed(m.getUUID()):null;
        var canopy=o.canopyBirth();
        if(canopy!=null)return SurfaceApproach.at(m,canopy.stand())?null:new SiteTarget(canopy.stand(),canopy.yaw(),"canopy");
        boolean helped=catcher!=null&&catcher!=m&&needsPlaceHat(m,catcher);
        if(!live&&catcher==null&&FamilyNest.large(m)){
            var centre=FamilyNest.largeCentre(m);
            var support=BedContainer.of(m,bed);
            if(centre!=null&&brood!=null&&support!=null){
                var stand=stemNestStand(m,brood,centre,support,log);
                if(stand!=null&&!GoTo.at(m,stand.at(),stand.yaw()))return new SiteTarget(stand.at(),stand.yaw(),"stem_nest");
                if(stand!=null)return null;
            }
        }
        boolean cushion=live&&care!=null&&!care.largeNest();
        if((helped||cushion)&&bed!=null){
            if(m.distanceToSqr(Vec3.atBottomCenterOf(bed))<=4){
                var exit=leaveNest(m,bed,helped?"catcher":"one_body_cushion_nest",log);
                return exit==null?null:new SiteTarget(exit,Float.NaN,"leave_nest");
            }
            return null;
        }
        if(live&&brood!=null&&brood.elapsed>=brood.duration-APPROACH_LEAD&&FamilyNest.largeCentre(m)!=null){
            var centre=FamilyNest.largeCentre(m);
            if(FamilyNest.onLargeFloor(m)&&LiveBirthGeometry.aims(m,brood.nextUnborn(),m.yBodyRot,centre,NEST_REACH))return null;
            var stand=liveNestStand(m,brood,centre,BedContainer.of(m,bed));
            if(stand!=null)return stand;
        }
        if(o.nestStand()!=null){
            Vec3 target=FamilyNest.restPosition(m,o.nestStand());
            if(target==null&&FamilyNest.large(m))target=FamilyNest.bedMiddle(m,o.nestStand());
            if(target!=null&&!SurfaceApproach.at(m,target))return new SiteTarget(target,Float.NaN,"nest");
        }
        return null;
    }
    boolean anchorsMother(){
        var b=brood();
        return !live&&b!=null&&!b.cancelled&&!b.complete();
    }

    /** Recheck the delivery stand after a genuine interruption or a receiver change. */
    private Intent stemSite(){
        var m=o.entity();
        var hat=placedHat();var c=catcher();
        if(hat==null||c==null){
            if(!(receiver instanceof Nest))return null;
            var site=motherSite(o,brood(),false,null,true);
            return site==null?null:new GoTo("birth_site",m,site.at(),now()+NEST_GRACE).facing(site.yaw());
        }
        if(self())return null;
        Vec3 best=null;
        float facing=0;
        for(float yaw:new float[]{hat.getYRot(),hat.getYRot()+180}){
            var offset=HatGeometry.catchPose(m,brood(),c,HatGeometry.Role.HELPER,Vec3.ZERO,yaw).at();
            var at=SurfaceApproach.floor(m,hat.position().subtract(offset));
            if(at==null||!m.level().noCollision(m,m.getBoundingBox().move(at.subtract(m.position()))))continue;
            if(best==null||m.distanceToSqr(at)<m.distanceToSqr(best)){best=at;facing=yaw;}
        }
        return best==null?null:new GoTo("stem_drop_site",m,best,now()+NEST_GRACE).around(c).facing(facing);
    }
    static Vec3 ripeFruit(YukkuriEntity mother,FamilyData.Brood brood,int index,UnaryOperator<Vec3> carried){
        var child=brood.children.get(index);
        return StemLine.release(brood.children.size(),index,mother.growthScale(),brood.variation,
                mother.getVariant(),child.variant,GrowthSize.physicalBirth(brood.kind,child),carried,mother.family().seatOf(brood));
    }

    private record StemStand(Vec3 at,float yaw,double error,double span,double tossSpan,double axisLength){}

    /** Centre the full-size fruit row on a long diagonal of the rounded square. Only the mother's stand is moved. */
    private static StemStand stemNestStand(YukkuriEntity mother,FamilyData.Brood brood,Vec3 centre,BedContainer support,boolean log){
        var bed=NestResting.LARGE;
        double halfAxis=(bed.half()-bed.corner())*Math.sqrt(2)+bed.corner();
        var local=new ArrayList<Vec3>();
        var widths=new ArrayList<Double>();
        for(int i=0;i<brood.children.size();i++){
            local.add(ripeFruit(mother,brood,i,UnaryOperator.identity()));
            widths.add(LiveBirthGeometry.unbornDimensions(brood.kind,brood.children.get(i)).scale(mother.getScale()).width()*.5);
        }
        Vec3 first=local.getFirst(),last=local.getLast();
        Vec3 row=FamilyGeometry.toWorld(Vec3.ZERO,0,1,first.subtract(last));
        float rowYaw=row.horizontalDistanceSqr()>0?SurfaceApproach.yaw(Vec3.ZERO,row):0;
        StemStand best=null;
        double bestRoute=Double.POSITIVE_INFINITY;
        for(float axisYaw:new float[]{45,135,225,315}){
            Vec3 axis=Vec3.directionFromRotation(0,axisYaw),across=new Vec3(axis.z,0,-axis.x);
            float yaw=Mth.wrapDegrees(axisYaw-rowYaw);
            double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
            double left=Double.POSITIVE_INFINITY,right=Double.NEGATIVE_INFINITY;
            double tossedLow=Double.POSITIVE_INFINITY,tossedHigh=Double.NEGATIVE_INFINITY;
            for(int i=0;i<local.size();i++){
                var point=FamilyGeometry.toWorld(Vec3.ZERO,yaw,mother.getScale(),local.get(i));
                double along=point.dot(axis),side=point.dot(across),radius=widths.get(i),toss=tossReach(point.y);
                low=Math.min(low,along-radius);high=Math.max(high,along+radius);
                left=Math.min(left,side-radius);right=Math.max(right,side+radius);
                tossedLow=Math.min(tossedLow,along-radius-toss);tossedHigh=Math.max(tossedHigh,along+radius+toss);
            }
            Vec3 ideal=centre.subtract(axis.scale((high+low)*.5)).subtract(across.scale((right+left)*.5));
            // The floor probe trims the body for terrain planning. A real walk can touch the higher rim with that trim
            // or finish anywhere within the arrival tolerance, so require room for the whole body over the level pad.
            int steps=Math.max(1,(int)Math.ceil(ideal.distanceTo(centre)/Walk.STAND_ARRIVED));
            for(int i=0;i<=steps;i++){
                Vec3 at=SurfaceApproach.restingFloor(mother,ideal.lerp(centre,i/(double)steps));
                if(at==null||!support.onFloor(at.y)||!support.standsInside(at.x-centre.x,at.z-centre.z))continue;
                double slack=SurfaceApproach.ARRIVAL;
                var body=mother.getBoundingBox().move(at.subtract(mother.position())).inflate(slack,0,slack);
                if(mother.level().getBlockCollisions(mother,body).iterator().hasNext())continue;
                double error=at.subtract(ideal).horizontalDistance();
                if(best!=null&&error>best.error()+1e-6)break;
                double route=SurfaceApproach.at(mother,at)?0:SurfaceApproach.routeLength(mother,at,null);
                if(!Double.isFinite(route))continue;
                if(best==null||error<best.error()-1e-6||route<bestRoute){
                    best=new StemStand(at,yaw,error,high-low,tossedHigh-tossedLow,2*halfAxis);
                    bestRoute=route;
                }
                break;
            }
        }
        if(best!=null&&log)GameplayLog.event(mother,"family","stem site facing yaw={} fruits={} stand={} centre={} rowSpan={} tossSpan={} supportAxis={} centringError={}",
                best.yaw(),brood.unborn(),GameplayLog.at(best.at()),GameplayLog.at(centre),
                best.span(),best.tossSpan(),best.axisLength(),best.error());
        return best;
    }
    /** How far sideways the strongest stem toss (BirthLaunch.STEM_MAX) carries a fruit while it falls {@code drop} blocks
     *  (vanilla air steps, Ballistic). */
    static double tossReach(double drop){
        double x=0,y=0,vx=BirthLaunch.STEM_MAX,vy=BirthLaunch.STEM_DROP;
        while(y>-drop){x+=vx;y+=vy;vx*=Ballistic.AIR_DRAG;vy=(vy-Ballistic.GRAVITY)*Ballistic.VERTICAL_DRAG;}
        return x;
    }
    /** In her large nest she lies back from the middle, off its way in, so that her child comes out over the bedding before her. */
    private static SiteTarget liveNestStand(YukkuriEntity m,FamilyData.Brood brood,Vec3 centre,BedContainer support){
        if(support==null)return null;
        int child=brood.nextUnborn();var care=FamilyNest.care(m);
        var front=care==null?Vec3.ZERO:Vec3.atLowerCornerOf(care.entrance().getNormal());
        double out=LiveBirthGeometry.position(m,child,Vec3.ZERO,0).horizontalDistance();
        for(double over=NEST_REACH-.2;over<NEST_REACH-.04;over+=.05){
            SiteTarget best=null;double nearest=Double.POSITIVE_INFINITY;
            for(int i=0;i<8;i++){
                float yaw=Mth.wrapDegrees(i*45);var back=Vec3.directionFromRotation(0,yaw).scale(-Math.max(0,out-over));
                if(back.dot(front)>1e-3||!support.takesPlace(back.x,back.z))continue;
                var at=SurfaceApproach.restingFloor(m,centre.add(back.x,.1,back.z));
                if(at==null||!support.onFloor(at.y)||m.distanceToSqr(at)>=nearest)continue;
                var body=m.getBoundingBox().move(at.subtract(m.position()));
                if(!m.level().getEntitiesOfClass(YukkuriEntity.class,body,other->other!=m&&other.isAlive()&&!other.isPassenger()).isEmpty()
                        ||!LiveBirthGeometry.clear(m,child,at,yaw))continue;
                best=new SiteTarget(at,yaw,"live_nest");nearest=m.distanceToSqr(at);
            }
            if(best!=null)return best;
        }
        return null;
    }
    private static Vec3 leaveNest(YukkuriEntity m,BlockPos bed,String why,boolean log){
        for(var side:Direction.Plane.HORIZONTAL){
            var at=SurfaceApproach.floor(m,Vec3.atBottomCenterOf(bed.relative(side,3)));
            if(at!=null&&SurfaceApproach.supported(m,at)&&m.life().reachable(BlockPos.containing(at),false)){
                if(log)GameplayLog.event(m,"family","near-term leave nest target={} reason={}",at,why);return at;
            }
        }
        if(log)GameplayLog.limited(m,"family","nest_exit_blocked",200,"near-term nest exit blocked nest={}",bed);
        return null;
    }
    /** The catcher's stand beside the mother for pre-labour recruitment: pure read when {@code log} is false. */
    static Rendezvous.Site findMeetingSite(YukkuriEntity m,YukkuriEntity c,FamilyData.Brood b,boolean live,boolean log){
        if(c==null||b==null||c==m)return null;
        int checked=0,routes=0;String why="no_floor";
        for(int radius=0;radius<=3&&routes<12;radius++)for(int side=0;side<(radius==0?1:8)&&routes<12;side++){
            double angle=side*Math.PI/4;
            var at=radius==0?m.position():SurfaceApproach.floor(m,m.position().add(Math.cos(angle)*radius,0,Math.sin(angle)*radius));
            if(at==null)continue;
            for(float turn:TURNS){
                checked++;float yaw=SurfaceApproach.yaw(at,c.position())+turn;
                var pose=HatGeometry.catchPose(m,b,c,HatGeometry.Role.HELPER,at,yaw);var stand=HatGeometry.stand(pose,c);
                why=refusal(m,c,b,live,at,pose,stand);
                if(why!=null)continue;
                if(routes++>=12)break;
                // He walks round her: a stand he only gets to through her is refused by his walk at once, and the catch with it.
                if((radius==0||SurfaceApproach.canApproach(m,at))&&Double.isFinite(SurfaceApproach.routeLength(c,stand.at(),m.getBoundingBox()))){
                    if(log)GameplayLog.event(c,"family","catch site selected brood={} mother={} station={} yaw={} helper={} checked={}",b.id,m.getUUID(),at,yaw,stand.at(),checked);
                    return new Rendezvous.Site(at,yaw,stand.at(),stand.yaw());
                }
                why="route";
            }
        }
        if(log)GameplayLog.event(c,"family","catch site search failed brood={} reason={} checked={}",b.id,why,checked);
        return null;
    }
    /** Why this meeting would not work, or null: both bodies supported, their footprints apart (hers with the full belly's front),
     *  the brim off her footprint (the catcher's stand lies outside it by construction) and clear of blocks. */
    private static String refusal(YukkuriEntity m,YukkuriEntity c,FamilyData.Brood b,boolean live,Vec3 at,HatGeometry.Pose pose,HatGeometry.Stand stand){
        if(!SurfaceApproach.supported(m,at))return "mother_support";
        if(!new HatProp(c,false).fits(pose.at(),pose.yaw()).ok())return "hat_support";
        if(!SurfaceApproach.supported(c,stand.at()))return "helper_support";
        double width=Math.max(pose.profile().brim()[0],pose.profile().brim()[1])*HatGeometry.unit(c);
        float belly=live?LiveBirthGeometry.belly(1,b.children.size()-b.unborn(),b.children.size()):0;
        var body=live?LiveBirthGeometry.bodyDimensions(m,m.growthScale(),belly).scale(m.getScale()).makeBoundingBox(at):m.getBoundingBox().move(at.subtract(m.position()));
        if(!m.level().noCollision(m,body))return "mother_belly_room";
        double foot=LiveBirthGeometry.footprint(m,belly);
        if(at.subtract(stand.at()).horizontalDistance()<foot+Occupancy.foot(c.getBbWidth()))return "parent_bodies_overlap";
        // A stem hat's near lip may lie under her front (stemClearance); a live catch keeps the whole brim off her footprint.
        if(live?HatGeometry.overlaps(pose,HatGeometry.unit(c),at,foot):at.subtract(pose.at()).horizontalDistance()<=HatGeometry.stemClearance(m,c)-.01)return "mother_brim_overlap";
        var p=pose.at();
        return m.level().getBlockCollisions(c,new AABB(p.x-width,p.y+.01,p.z-width,p.x+width,p.y+.3,p.z+width)).iterator().hasNext()?"hat_blocked":null;
    }
    /** Turns (and if her spot was too tight for the brim, steps to) the meeting pose before the catcher drops the hat. */
    private Intent turnForPlace(){
        if(self()||placeSite==null)return null;
        var m=o.entity();
        return new GoTo("place_face",m,placeSite.a(),now()+Math.max(40,window())).facing(placeSite.yawA());
    }
    /** The catcher's own hat, set down before the outlet (or under the stem) from the authored stand, at the clip's release marker. */
    private Intent placeHat(){
        var m=o.entity();var c=catcher();var b=brood();
        if(c==null||b==null)return null;
        var role=self()?HatGeometry.Role.SELF:HatGeometry.Role.HELPER;var prop=new HatProp(c,self());
        var from=!self()&&placeSite!=null?placeSite.a():m.position();
        float motherYaw=!self()&&placeSite!=null?placeSite.yawA():m.yBodyRot;
        var pose=HatGeometry.catchPose(m,b,c,role,from,motherYaw);
        if(self()&&!dryRoom(c,pose.at())){
            // On her own she sets the hat in front of where she stands: at a water's edge she first walks to the nearest ground
            // whose hat spot (in front of her as she arrives) has dry floor all round it, so the hat does not take the water.
            search:for(int radius=1;radius<=4;radius++)for(int side=0;side<8;side++){
                double angle=side*Math.PI/4;
                var at=SurfaceApproach.floor(m,m.position().add(Math.cos(angle)*radius,0,Math.sin(angle)*radius));
                if(at==null||!m.level().noCollision(m,m.getBoundingBox().move(at.subtract(m.position()))))continue;
                if(dryRoom(c,HatGeometry.catchPose(m,b,c,role,at,SurfaceApproach.yaw(m.position(),at)).at())){from=at;break search;}
            }
        }
        var stand=HatGeometry.stand(pose,c);var walked=from!=m.position();
        float usedYaw=motherYaw;
        return new GoTo("place_hat",c,self()?from:stand.at(),now()+Math.max(40,window())).around(self()?null:m)
                .facing(self()?Float.NaN:stand.yaw()).until(prop::deployed).then(()->{
                    // Where she stands and faces on arrival (a walk turns her), not where she stood when the walk was planned.
                    var put=self()&&walked?HatGeometry.catchPose(m,b,c,role,m.position(),m.yBodyRot)
                            :!self()&&placeSite!=null?HatGeometry.catchPose(m,b,c,role,m.position(),usedYaw):pose;
                    return new PlaceProp(prop,put.at(),put.yaw());
                });
    }
    /** The ground round a hat spot is level, dry and bears it: no water, step or wall under any part of the brim. */
    private static boolean dryRoom(YukkuriEntity c,Vec3 at){
        var level=c.level();int r=(int)Math.ceil(HullBounds.RADIUS*HatScale.of(c)/HullBounds.SCALE);
        for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++){
            var cell=BlockPos.containing(at.x+dx,at.y,at.z+dz);
            if(!level.getFluidState(cell).isEmpty()||!level.getBlockState(cell).getCollisionShape(level,cell).isEmpty()
                    ||!level.getBlockState(cell.below()).isFaceSturdy(level,cell.below(),Direction.UP))return false;
        }
        return true;
    }
    /** The catcher while the young come and after: with the hat (Attend), or (no hat) beside the outlet to cheer. */
    private Intent attend(){
        var m=o.entity();var c=catcher();
        if(c==null||self())return null;
        var hat=placedHat();
        if(hat!=null)return new Attend(hat,c);
        var forward=Vec3.directionFromRotation(0,m.yBodyRot);var side=new Vec3(-forward.z,0,forward.x);
        for(int sign:new int[]{1,-1}){
            var spot=SurfaceApproach.floor(c,m.position().add(forward.scale(m.getBbWidth()*.45)).add(side.scale(sign*(LiveBirthGeometry.footprint(m,o.liveBelly())+Occupancy.foot(c.getBbWidth())+.05))));
            if(spot!=null&&m.level().noCollision(c,c.getBoundingBox().move(spot.subtract(c.position()))))
                return new GoTo("attend",c,spot,now()+NEST_GRACE).around(m).facing(SurfaceApproach.yaw(spot,m.family().brood()==null?m.position():LiveBirthGeometry.position(m,0)));
        }
        return null;
    }
    /**
     * The catcher with the hat from the first birth until it goes back on (项目设计): at a stand outside its brim, turned where
     * its eyes are ({@link #watchPoint}), watching, its greeting hop included (the hop's one owner). Through the labour the
     * clip's own stand first, then the other stands round the hat (HatGeometry.stands) off her side of it; after the labour
     * where it stands (outside the brim and near), then the nearest ones. A stand it cannot get to is not chosen again in the
     * same world, so the next one is. It only attends the young ({@code unloads()} false): the crawlers gather at its side,
     * nobody is asked off. Never satisfied, the beat ends it.
     */
    private final class Attend implements HostIntent {
        private final PlacedHatEntity hat;
        private final YukkuriEntity c;
        private final boolean labour=attending();
        private final long until=now()+2400;
        private final List<Method> stands=new ArrayList<>();
        private Welcome hopped;
        private Attend(PlacedHatEntity hat,YukkuriEntity c){
            this.hat=hat;this.c=c;var m=o.entity();
            var here=HatGeometry.outside(hat,c,c.position(),Math.min(WATCH_REACH,c.position().subtract(hat.position()).horizontalDistance()));
            var first=labour?new Watch("clip",HatGeometry.stand(HatGeometry.poseOf(hat),c).at()):new Watch("here",here);
            var all=HatGeometry.stands(hat,c);
            for(int i=0;i<all.size();i++){
                var s=all.get(i);
                // Through the labour none between her and the hat, where the newborns come over the near brim.
                if(labour&&s.at().distanceToSqr(m.position())<hat.position().distanceToSqr(m.position()))continue;
                stands.add(new Watch("stand_"+i,s.at()));
            }
            stands.sort(Comparator.comparingDouble(w->((Watch)w).stand.distanceToSqr(c.position())));
            stands.addFirst(first);
        }
        @Override public String id(){return "attend_hat";}
        @Override public SurfaceHost host(){return hat;}
        @Override public java.util.UUID unloadTarget(){return null;}
        @Override public boolean satisfied(){return false;}
        @Override public long deadline(){return until;}
        @Override public List<Method> methods(){return stands;}
        private final class Watch implements Method {
            private final String id;
            private final Vec3 stand;
            private Vec3 at;
            private boolean settled;
            private Watch(String id,Vec3 stand){this.id=id;this.stand=stand;}
            @Override public String id(){return id;}
            @Override public Feasibility applicable(){
                if(hat.isRemoved()||!hat.catches())return Feasibility.of(Reason.TARGET_GONE,0,"hat_gone");
                return (at=SurfaceApproach.floor(c,stand))==null?Feasibility.of(Reason.NO_SUPPORT,0,"no_floor"):Feasibility.pass();
            }
            @Override public Set<Reason> reduces(){return Set.of(Reason.NO_PATH,Reason.NO_PROGRESS,Reason.NO_SUPPORT);}
            /** At its stand: arrived the first time; once settled, jostled by no more than the walking slack the stand keeps from
             *  the brim (Walk.STAND_ARRIVED within HatGeometry.STAND_MARGIN), so a bump never sends it round on a step back. */
            private boolean there(){return settled?c.position().subtract(at).horizontalDistance()<=Walk.STAND_ARRIVED:SurfaceApproach.arrived(c,at);}
            private boolean facingWatch(){return Math.abs(Mth.wrapDegrees(SurfaceApproach.yaw(c.position(),watchPoint())-c.yBodyRot))<=Face.FACE_ARRIVED;}
            @Override public Step next(){
                if(!there())return new Step.Do(labour?Walk.around(at,o.entity()):new Walk(at));
                // Turned the way its eyes look, from where it really stands (the look control's own bearing): the body follows the
                // head there by itself, so a turn is owed only on arrival or when what it watches has moved.
                var look=watchPoint();
                if(!facingWatch())return new Step.Do(new Face(SurfaceApproach.yaw(c.position(),look)));
                if(!settled){
                    settled=true;
                    GameplayLog.limited(c,"choreo","catcher_attending."+id,1200,"catcher attending yaw={} stand={} look={} beat={} hat={}", () -> new Object[]{
                                String.format(Locale.ROOT,"%.1f",c.yBodyRot),id,GameplayLog.at(look),beat(),hat.getUUID()});
                }
                var hello=c.family().greetHop();
                if(hello!=null&&!hello.equals(hopped)){hopped=hello;return new Step.Do(new Gesture(Gesture.Kind.HOP_SMALL));}
                return new Step.Wait(()->!there()||!facingWatch()||c.family().greetHop() instanceof Welcome w&&!w.equals(hopped),(int)(until-now())+1,"attend");
            }
        }
    }
    /** Put the hat back on (shared with the orphan-hat errand). */
    static Intent takeHat(YukkuriEntity c,PlacedHatEntity hat,long deadline){return c==null||hat==null?null:new TakeHat(c,hat,deadline);}
    /**
     * Walk to a stand outside the brim (HatGeometry.stands: the hat_on clip's own turned about the hat, nearest first), face its
     * yaw and run TakeProp; the errand ends once the clip has carried the hat to the head. A stand that failed is not chosen again
     * in the same world, so the runner goes on to the next one.
     */
    private static final class TakeHat implements HostIntent {
        private final YukkuriEntity c;
        private final PlacedHatEntity hat;
        private final HatProp prop;
        private final long deadline;
        private final List<Method> stands=new ArrayList<>();
        private TakeHat(YukkuriEntity c,PlacedHatEntity hat,long deadline){
            this.c=c;this.hat=hat;this.deadline=deadline;prop=new HatProp(c,hat.role()==HatGeometry.Role.SELF);
            var all=HatGeometry.stands(hat,c);
            for(int i=0;i<all.size();i++)stands.add(new From(i,all.get(i)));
            stands.sort(Comparator.comparingDouble(m->((From)m).stand.at().distanceToSqr(c.position())));
        }
        @Override public String id(){return "take_hat";}
        @Override public SurfaceHost host(){return hat;}
        @Override public boolean satisfied(){return prop.worn()&&!(c.motor().current() instanceof TakeProp);}
        @Override public long deadline(){return deadline;}
        @Override public List<Method> methods(){
            var out=new ArrayList<>(stands);
            // Read at each pick: a side somebody sits on waits while another is free (stable, so still nearest first).
            out.sort(Comparator.comparing(m->((From)m).taken()));
            return out;
        }
        private final class From implements Method {
            private final int index;
            private final HatGeometry.Stand stand;
            private Vec3 at;
            private boolean acted;
            private From(int index,HatGeometry.Stand stand){this.index=index;this.stand=stand;}
            @Override public String id(){return "stand_"+index;}
            private boolean taken(){
                var floor=SurfaceApproach.floor(c,stand.at());
                return floor!=null&&Encounter.blockingStand(c,floor);
            }
            @Override public Feasibility applicable(){
                if((at=SurfaceApproach.floor(c,stand.at()))==null)return Feasibility.of(Reason.NO_SUPPORT,0,"no_floor");
                // Only a stand the braid or the mouth reaches the hat from (TakeProp asks the same of the body there).
                return ContactGeometry.reachesFrom(c,at,hat)?Feasibility.pass():Feasibility.of(Reason.NO_CONTACT,0,"out_of_reach");
            }
            @Override public Set<Reason> reduces(){return Set.of(Reason.NO_PATH,Reason.NO_PROGRESS,Reason.NO_CONTACT,Reason.NO_SUPPORT);}
            @Override public Step next(){
                if(c.position().subtract(at).horizontalDistance()>Walk.STAND_ARRIVED||Math.abs(c.getY()-at.y)>=.08){
                    acted=false;return new Step.Do(Walk.stand(at,1));
                }
                if(Math.abs(Mth.wrapDegrees(stand.yaw()-c.yBodyRot))>Face.FACE_ARRIVED){acted=false;return new Step.Do(new Face(stand.yaw()));}
                if(acted)return null;
                acted=true;return new Step.Do(new TakeProp(prop));
            }
        }
    }
    /** The attempt owns its bounded candidates; new Deliver instances never restart the search. */
    private List<Vec3> points(PlacedHatEntity hat){
        if(receiverPoints==null)receiverPoints=hat.hollowPlaces(FamilyData.BirthKind.LIVE,brood().children.get(pushing)).stream().map(hat.frame()::toLocal).toList();
        return receiverPoints.stream().map(hat.frame()::toWorld).toList();
    }
    private double score(PlacedHatEntity hat,Vec3 out,Vec3 aim,float yaw){
        var end=hat.catches()?hat.frame().toWorld(hat.spots().get("centre")):out.add(Vec3.directionFromRotation(0,yaw).scale(.2));
        return aim.subtract(end).horizontalDistanceSqr();
    }
    private void riskyExit(PlacedHatEntity hat,float yaw){
        if(choices==null){
            choices=new ArrayList<>();var m=o.entity();var out=LiveBirthGeometry.position(m,pushing,yaw);
            var aim=points(hat).stream().filter(p->BirthLaunch.ahead(out,p,yaw)>0)
                    .min(Comparator.comparingDouble(p->score(hat,out,p,yaw))).orElse(null);
            if(aim!=null)choices.add(new Exit(pushing,hat.getUUID(),yaw-hat.getYRot(),hat.frame().toLocal(aim),LiveBirthGeometry.CATCH_ARC_TICKS));
        }
        exit=choices.isEmpty()?null:choices.getFirst();
    }
    private void discardExit(String why){
        choices=null;
        exit=null;qualificationTick=-1;qualificationMisses=0;rejection=why;
        deliveryReadout("discarded",why);
    }
    private record Aim(Vec3 at,Vec3 out,float yaw,double score) {}
    private void search(PlacedHatEntity hat){
        choices=new ArrayList<>();var m=o.entity();var child=brood().children.get(pushing);var places=points(hat);
        int clear=0,forward=0,room=0;double ahead=Double.NEGATIVE_INFINITY;
        var aims=new ArrayList<Aim>();var offset=LiveBirthGeometry.exitOffset(m,pushing);
        for(var aim:places){
            float yaw=SurfaceApproach.yaw(m.position(),aim);var out=LiveBirthGeometry.position(m,offset,m.position(),yaw);
            double reach=BirthLaunch.ahead(out,aim,yaw);ahead=Math.max(ahead,reach);
            if(reach<=0)continue;
            yaw=SurfaceApproach.yaw(out,aim);out=LiveBirthGeometry.position(m,offset,m.position(),yaw);
            if(BirthLaunch.ahead(out,aim,yaw)<=0)continue;
            forward++;aims.add(new Aim(aim,out,yaw,score(hat,out,aim,yaw)));
        }
        aims.sort(Comparator.comparingDouble(Aim::score));var facings=new HashMap<Float,Boolean>();
        for(var aim:aims){
            if(!facings.computeIfAbsent(aim.yaw(),yaw->LiveBirthGeometry.clear(m,pushing,yaw)))continue;
            clear++;if(!BirthLaunch.room(m,child,hat,m.position(),aim.yaw(),aim.at()))continue;room++;
            var plan=BirthLaunch.qualify(m,child,hat,m.position(),aim.out(),aim.yaw(),aim.at());
            if(plan==null)continue;
            choices.add(new Exit(pushing,hat.getUUID(),aim.yaw()-hat.getYRot(),hat.frame().toLocal(aim.at()),plan.ticks()));break;
        }
        String why=!choices.isEmpty()?"":places.isEmpty()?"no_cavity":forward==0?"cavity_behind_outlet":clear==0?"outlet_blocked":room==0?"cavity_occupied":"no_nominal_contact";
        if(!why.equals(rejection)){
            rejection=why;GameplayLog.limited(m,"family","birth_exit_geometry",200,
                    "birth exit geometry places={} clear={} forward={} room={} furthestForward={} rejection={}",places.size(),clear,forward,room,ahead,rejection);
        }
    }
    private final class Deliver implements Intent, Method {
        private final boolean any;
        private final long deadline;
        private float yaw=Float.NaN;
        private Deliver(boolean any){this.any=any;deadline=any?now()+1200:exitUntil;}
        private float choose(){
            var hat=placedHat();var m=o.entity();
            if(any||hat==null){
                yaw=LiveBirthGeometry.exitYaw(m,pushing,receiver instanceof Nest?FamilyNest.largeCentre(m):null,NEST_REACH,hat==null&&receiver instanceof Ground);
                if(hat!=null&&!Float.isNaN(yaw))riskyExit(hat,yaw);
                return yaw;
            }
            if(choices==null)search(hat);
            if(exit==null&&!choices.isEmpty()){
                exit=choices.getFirst();qualificationTick=-1;qualificationMisses=0;rejection="";
                deliveryReadout("qualified","turn");
            }
            return yaw=exit==null?Float.NaN:hat.getYRot()+exit.yaw();
        }
        @Override public String id(){return any?"turn_to_any_exit":"turn_to_exit";}
        private double turnTolerance(){return !any&&exit!=null?CATCH_YAW:Face.FACE_ARRIVED;}
        @Override public boolean satisfied(){
            var m=o.entity();var hat=placedHat();
            return !Float.isNaN(yaw)&&Math.abs(Mth.wrapDegrees((exit!=null&&hat!=null?hat.getYRot()+exit.yaw():yaw)-m.yBodyRot))<=turnTolerance()
                    &&LiveBirthGeometry.clear(m,pushing,m.yBodyRot)
                    &&(any||hat==null||exit!=null&&catcherReady(hat)&&qualified(hat));
        }
        @Override public long deadline(){return deadline;}
        @Override public List<Method> methods(){return List.of(this);}
        @Override public Feasibility applicable(){return brood()==null?Feasibility.of(Reason.TARGET_GONE,0,"brood_gone"):Feasibility.pass();}
        @Override public Set<Reason> reduces(){return Set.of(Reason.NO_PROGRESS);}
        @Override public Step next(){
            int left=(int)Math.max(1,deadline-now());
            if(!any&&pushing>0&&placedHat()!=null){
                var sibling=brood().children.get(pushing-1);
                // The sibling can cover the outlet in flight and changes the hat's free room at contact.
                if(inFlight(sibling)){
                    rejection="sibling_in_flight";
                    return new Step.Wait(()->!inFlight(sibling),left,"sibling_in_flight");
                }
            }
            if(rejection.equals("sibling_in_flight"))rejection="";
            if(Float.isNaN(choose()))return new Step.Wait(()->false,left,"no_safe_exit");
            double tolerance=turnTolerance();
            return Math.abs(Mth.wrapDegrees(yaw-o.entity().yBodyRot))>tolerance?new Step.Do(new Face(yaw,tolerance)):new Step.Wait(this::satisfied,left,"outlet_clear");
        }
        private boolean inFlight(FamilyData.Child sibling){
            return !sibling.landed&&o.level().getEntity(sibling.id) instanceof YukkuriEntity kit&&kit.isAlive();
        }
    }
    private boolean qualified(PlacedHatEntity hat){
        if(qualificationTick!=now()){
            qualificationTick=now();var m=o.entity();var start=LiveBirthGeometry.position(m,pushing);
            var plan=BirthLaunch.forward(start,hat.frame().toWorld(exit.aim()),m.yBodyRot,exit.ticks());
            qualification=plan!=null&&exit.hat().equals(hat.getUUID())&&BirthLaunch.catches(m,brood().children.get(pushing),hat,m.position(),start,m.yBodyRot,plan);
            qualificationMisses=qualification?0:qualificationMisses+1;
        }
        return qualification;
    }
    FamilyData.Brood brood(){return broodId==null?null:FamilyData.get(o.level()).brood(broodId);}
    YukkuriEntity catcher(){var id=role(CATCHER);return id!=null&&o.level().getEntity(id) instanceof YukkuriEntity c&&c.isAlive()?c:null;}
    private boolean self(){return o.entity().getUUID().equals(role(CATCHER));}
    /** The catch hat this birth set down, while it is in the world. */
    PlacedHatEntity placedHat(){
        return receiver instanceof PlacedHat p&&p.host()!=null&&o.level().getEntity(p.host()) instanceof PlacedHatEntity hat&&!hat.isRemoved()&&hat.catches()?hat:null;
    }
    boolean cabinChosen(){return receiver instanceof Cabin;}
    BirthCabin cabin(){
        return receiver instanceof Cabin c&&o.level().getEntity(c.host()) instanceof PlacedHatEntity hat
                ?hat.behavior().birthCabin(hat,o.entity()):null;
    }
    /** A place for an onlooker to stand: clear of her outlet, of the catcher and of the catch hat, so the ring never blocks the birth. */
    boolean clearForOnlooker(Vec3 at){
        if(o.entity().family().brood()!=null&&at.distanceTo(LiveBirthGeometry.position(o.entity(),0))<ONLOOKER_CLEAR)return false;
        var c=catcher();
        if(c!=null&&c!=o.entity()&&at.distanceTo(c.position())<ONLOOKER_CLEAR)return false;
        var hat=placedHat();
        return hat==null||at.distanceTo(hat.position())>=ONLOOKER_CLEAR+hat.getBbWidth()/2;
    }
    /** The newest landing while its greeting lasts (80 ticks, project original). */
    Welcome welcome(long now){return welcome!=null&&now-welcome.tick()<=80?welcome:null;}
    /** What is left of her belly once the last child is out: whole until the postpartum rest begins. */
    float restingBelly(){
        if(!live)return 0;
        if("linger".equals(beat()))return LiveBirthGeometry.restingBelly(now()-beatTick());
        var b=brood();return b==null||b.complete()&&!b.cancelled?LiveBirthGeometry.restingBelly(0):0;
    }
    /** Since when she rests after the last birth, or -1. */
    long restSince(){return live&&"linger".equals(beat())?beatTick():-1;}
    String hold(){return hold;}
    /** The labour (or the drops) is on: the catcher holds the hat's brim, or cheers beside the outlet. */
    boolean attending(){return live?LABOUR.contains(beat()):STEM_LABOUR.contains(beat());}
    /** While a real catch is still under way, ordinary comfort can wait for the last delivery. */
    boolean catching(){return attending()&&placedHat()!=null&&brood()!=null&&!brood().complete();}
    /** The attendant's actual supported stand, observed from the mother's tick. Self and unattended hats have no attendant. */
    private boolean catcherReady(PlacedHatEntity hat){
        if(!hat.steady())return false;
        if(self()||role(CATCHER)==null)return true;
        var c=catcher();
        if(c==null||!c.onGround()||c.motor().current() instanceof Walk)return false;
        var role=c.family().birthRole();
        var local=hat.frame().toLocal(c.position());
        return role!=null&&role.choreography()==this&&c.distanceToSqr(hat)<=WATCH_REACH*WATCH_REACH
                &&hat.profile().clearance(local.x,local.z)*hat.unit()>=Occupancy.foot(c.getBbWidth());
    }
    /** The catcher watches: her through the labour, the young in the linger after it. */
    boolean watching(){return attending()||"linger".equals(beat());}
    /** The one point a watching catcher looks at (FamilyLife.watchBirth) and so turns to (Attend): her outlet until the labour
     *  is over, then the young in the hat. */
    Vec3 watchPoint(){var hat=attending()?null:placedHat();return hat!=null?hat.position():brood()==null||o.entity().family().brood()==null?o.entity().position():LiveBirthGeometry.position(o.entity(),0);}
    String describe(){return "beat="+beat()+" receiver="+receiver.kind()+" roles="+roles().keySet()+" hold="+hold;}
    private int firstUnborn(){var b=brood();return b==null?0:b.nextUnborn();}
    private int toTerm(){var b=brood();return b==null?0:Math.max(0,b.duration-b.elapsed);}
    /** Ticks left of the one placement window (the rest of the gestation plus CATCH_WAIT), fixed the first time it is asked. */
    private int window(){if(windowEnd==0)windowEnd=now()+toTerm()+CATCH_WAIT;return (int)Math.max(1,windowEnd-now());}
    private static boolean interrupted(Report r){return r.verdict()==Report.Verdict.INTERRUPTED;}
    /** The hat the catcher has set down near the mother, found by its owner (also after the catcher herself is lost). */
    private PlacedHatEntity catcherHat(){
        var id=role(CATCHER);
        return id==null?null:o.level().getEntitiesOfClass(PlacedHatEntity.class,o.entity().getBoundingBox().inflate(8),h->h.catches()&&id.equals(h.ownerYukkuri())).stream().findFirst().orElse(null);
    }
    private int pushTicks(){var b=brood();return b==null?1:Math.max(1,b.duration+LiveBirthGeometry.birthTick(pushing)-b.elapsed)+NEST_GRACE+CATCH_WAIT;}
    private long now(){return o.level().getGameTime();}
}
