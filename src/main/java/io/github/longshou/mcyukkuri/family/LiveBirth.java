package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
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
import io.github.longshou.mcyukkuri.intent.WorldSignature;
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
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * The birth as one choreography, conducted by the mother's {@link FamilyLife} from sprouting for STEM, or over the last
 * {@value #APPROACH_LEAD} ticks of a LIVE gestation. Roles: the mother, and the catcher (a Marisa father nearby,
 * hatted or not, else a hatted Marisa mother herself). The receiver is a hat the catcher sets down, a large nest or the ground. Both tables share the
 * site, meeting, hat and cleanup beats; LIVE adds the labour beats, STEM one drop beat. The labour clock ({@link #conductData})
 * only advances the brood ledger; the bodies move through their own BirthGoal.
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
    private static final Set<String> BEFORE_HAT=Set.of("site","meet","regroup","hat_wait","place"),LABOUR=Set.of("term","exit","exit_any","push","drop"),
            STEM_LABOUR=Set.of("stem_term","stem_site","drop");
    /** Where the newborns are meant to come down ({@code Receiver}); a placed hat's host is set once it is down. */
    sealed interface Receiver permits PlacedHat, Cabin, Nest, Ground { default String kind(){return getClass().getSimpleName();} }
    record PlacedHat(UUID host) implements Receiver {}
    record Cabin(UUID host) implements Receiver {}
    record Nest() implements Receiver {}
    record Ground() implements Receiver {}
    /** A newborn's real landing, greeted by its father and siblings from their own ticks. */
    record Welcome(UUID baby, long tick) {}

    private final FamilyLife o;
    private final UUID broodId;
    private final boolean live;
    // The receiver, outlet flags and qualified exit are saved; searches are rebuilt from the world.
    private Receiver receiver=new Ground();
    private Rendezvous meeting;
    /** Meeting sites that failed, kept out of the search for NEST_GRACE ticks (bounded, never saved). */
    private record Excluded(Vec3 mother,Vec3 helper,long until){}
    private final List<Excluded> excluded=new ArrayList<>();
    private long windowEnd,cleanupEnd;
    /** Once widened for this child, a miss is allowed; the outlet still needs dry ground and body clearance. */
    private boolean unprotected,forced;
    private int pushing,welcomed,unloads,takes;
    private Welcome welcome;
    /** The world the last cleanup step failed in: the same step waits until it has changed (never saved). */
    private WorldSignature failed;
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
    private String rejection="";
    LiveBirth(FamilyLife o,UUID broodId,boolean live){super(live?"live_birth":"stem_birth","site");this.o=o;this.broodId=broodId;this.live=live;}
    /** Casts a new birth: who catches, and so what receives (a hat, else her large nest, else the ground). */
    static LiveBirth cast(FamilyLife o,FamilyData.Brood brood){
        var birth=new LiveBirth(o,brood.id,brood.kind==FamilyData.BirthKind.LIVE);birth.bind(MOTHER,o.entity().getUUID());
        var hat=PlacedHatEntity.find(o.entity());
        var cabin=hat==null?null:hat.behavior().birthCabin(hat,o.entity());
        if(birth.live&&cabin!=null&&cabin.fits(brood))birth.receiver=new Cabin(hat.getUUID());
        else birth.recast(catcher(o.entity(),brood));
        return birth;
    }
    /** Binds the catcher and picks the receiver: the catcher's hat (already down, or to be set
     *  down; one whose hat is out as a boat catches nothing and is not cast), else the large nest or the ground. */
    private void recast(YukkuriEntity catcher){
        var mother=o.entity();
        var hat=catcher==null?null:PlacedHatEntity.find(catcher);boolean boat=hat!=null&&!hat.catches();
        bind(CATCHER,catcher==null||boat?null:catcher.getUUID());
        if(catcher!=null&&!boat&&HatProp.usable(catcher)&&!(catcher==mother&&FamilyNest.large(mother)))receiver=new PlacedHat(hat==null?null:hat.getUUID());
        else receiver=FamilyNest.large(mother)?new Nest():new Ground();
    }
    /** A cast made while no catching hat was down (her own floated as a boat) is cast again once one can catch. */
    private void recastIfBare(){
        if(!(receiver instanceof Ground)||role(CATCHER)!=null||brood()==null||!(catcher(o.entity(),brood()) instanceof YukkuriEntity c))return;
        recast(c);
        if(role(CATCHER)!=null)GameplayLog.event(c,"family","catch duty noticed brood={} mother={} beat={} receiver={}",brood().id,o.entity().getUUID(),beat(),receiver.kind());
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
        var t=new HashMap<String,Beat>();String labour=live?"term":"stem_term";
        t.put("site",new Beat.Perform(Beat.roles(MOTHER,this::site),()->Math.max(PAUSE,toTerm()),"sited","sited"));
        t.put("sited",new Beat.Branch(r->{
            recastIfBare();
            return interrupted(r)?"site":receiver instanceof PlacedHat p&&p.host()==null?self()?"hat_wait":"find":labour;
        }));
        // A failed site stays out for NEST_GRACE ticks: the search picks another one or waits for the world to change.
        t.put("find",new Beat.Branch(r->(meeting=meet())!=null?"meet":!excluded.isEmpty()&&window()>PAUSE?"regroup":nocatch("no_site")));
        t.put("meet",new Beat.Perform(Beat.roles(CATCHER,()->meeting.forB(),MOTHER,()->meeting.forA()),this::window,"met","nocatch"));
        t.put("met",new Beat.Branch(r->{
            if(r.done())return "hat_wait";
            if(!interrupted(r)){if(excluded.size()>=32)excluded.removeFirst();excluded.add(new Excluded(meeting.site().a(),meeting.site().b(),now()+NEST_GRACE));}
            return window()>PAUSE?"regroup":nocatch("rendezvous_"+r.detail());
        }));
        t.put("regroup",new Beat.Await(Beat.roles(MOTHER,null),()->false,()->PAUSE,"find","find"));
        // At her side (or, catching herself, where she stands) until labour is near: the hat comes off only then.
        t.put("hat_wait",new Beat.Await(Beat.roles(MOTHER,null,CATCHER,null),this::labourNear,this::window,"place","nocatch"));
        t.put("place",new Beat.Perform(Beat.roles(CATCHER,this::placeHat,MOTHER,null),()->Math.max(40,window()),"placed","nocatch"));
        t.put("placed",new Beat.Branch(this::placed));
        t.put("nocatch",new Beat.Branch(r->nocatch("placement_timeout")));
        if(live){
            t.put("term",new Beat.Await(Beat.roles(MOTHER,null,CATCHER,this::attend),()->brood()==null||toTerm()<=0,()->toTerm()+1200,receiver instanceof Cabin?"push":"exit","term"));
            t.put("exit",new Beat.Perform(Beat.roles(MOTHER,()->new Deliver(false),CATCHER,this::attend),()->(int)Math.max(1,exitUntil-now()),"turned","exit_any"));
            t.put("exit_any",new Beat.Perform(Beat.roles(MOTHER,()->new Deliver(true),CATCHER,this::attend),()->1200,"turned_any","force"));
            t.put("turned",new Beat.Branch(r->r.done()?"push":now()<exitUntil?"exit":"exit_any"));
            t.put("turned_any",new Beat.Branch(r->r.done()?"push":interrupted(r)?"exit_any":"force"));
            // The receiver's safety window expired; labour still needs dry ground and a clear outlet.
            t.put("force",new Beat.Branch(r->{
                if(!o.deliveryGrounded())return "term";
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
            t.put("linger",new Beat.Present(Beat.roles(MOTHER,null,CATCHER,this::attend),Behaviors.POSTPARTUM,LiveBirthGeometry.RECOVERY,"lingered"));
        }else{
            t.put("stem_term",new Beat.Await(Beat.roles(MOTHER,null,CATCHER,this::attend),()->brood()==null||toTerm()<=0,
                    ()->toTerm()+40,"stem_site","stem_site"));
            t.put("stem_site",new Beat.Perform(Beat.roles(MOTHER,this::stemSite,CATCHER,this::attend),
                    ()->NEST_GRACE,"drop","drop"));
            t.put("drop",new Beat.Await(Beat.roles(MOTHER,null,CATCHER,this::attend),()->brood()==null||brood().complete(),()->toTerm()+1240,"linger","drop"));
            t.put("linger",new Beat.Present(Beat.roles(MOTHER,null,CATCHER,this::attend),"",120,"lingered"));
        }
        t.put("lingered",new Beat.Branch(r->placedHat()!=null&&catcher()!=null?"unload":null));
        // The cleanup has one deadline from the end of the linger and at most four real attempts of each step: a failed step is
        // tried again only once the world it failed in has changed, the catcher attending meanwhile; then the hat errand.
        t.put("unload",new Beat.Perform(Beat.roles(CATCHER,()->placedHat()==null||catcher()==null?null:new Unload(placedHat(),catcher(),false)),
                ()->Math.min(Unload.DEADLINE_TICKS+40,cleanupLeft()),"unloaded","unloaded"));
        t.put("unloaded",new Beat.Branch(this::unloaded));
        t.put("rest",new Beat.Await(Beat.roles(CATCHER,this::attend),()->placedHat()==null||failed==null||!failed.equals(cleanupWorld()),this::cleanupLeft,"rested","rested"));
        t.put("rested",new Beat.Branch(r->placedHat()==null||catcher()==null?null:placedHat().getPassengers().isEmpty()?"take_hat":"unload"));
        t.put("take_hat",new Beat.Perform(Beat.roles(CATCHER,()->takeHat(catcher(),placedHat(),now()+600)),()->Math.min(600,cleanupLeft()),"taken","taken"));
        t.put("taken",new Beat.Branch(r->{
            if(r.done()||placedHat()==null)return caption(catcher(),"帽子已戴回头上");
            if(catcher()==null)return null;
            failed=cleanupWorld();return "rest";
        }));
        return t;
    }

    @Override protected void entered(String beat){
        var c=catcher();
        switch(beat){
            case "meet" -> BirthStaging.caption(c,"父油察觉母油临产，走向她面前的出口");
            case "hat_wait" -> { if(!self())BirthStaging.caption(c,"接生者守在母油身旁看着她，快生了才摘帽"); }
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
        if(!beat.equals("unload")&&!beat.equals("take_hat"))return;
        if(cleanupEnd==0)cleanupEnd=now()+Unload.DEADLINE_TICKS+1200;
        int entries=beat.equals("unload")?++unloads:++takes;
        if(entries<=4&&now()<cleanupEnd){
            // Said once: a later entry is the same step tried in a changed world.
            if(entries==1&&beat.equals("take_hat"))BirthStaging.caption(c,self()?"接生者把帽子戴回头上（hat_on_self）":"幼体已被放出，接生者用辫子把帽子戴回（hat_on）");
            return;
        }
        var hat=placedHat();
        GameplayLog.event(c==null?o.entity():c,"family","catch cleanup gave up hat={} passengers={} reason={} unloads={} takes={}",hat==null?null:hat.getUUID(),
                hat==null?0:hat.getPassengers().size(),entries>4?beat+"_retries":"cleanup_deadline",unloads,takes);
        jump(null,"cleanup_exhausted"); // the owner's hat errand (FamilyLife.hatChore) takes the hat over
    }
    /** The labour clock for live gestation and pushes, or the release of ripe stem fruit. */
    @Override protected void conductData(long now){
        var b=brood();
        while(b!=null&&welcomed<b.children.size()&&b.children.get(welcomed).born&&b.children.get(welcomed).landed){
            // Each born child that has really landed is greeted once, from its landing on.
            var child=b.children.get(welcomed++);welcome=new Welcome(child.id,now);
            if(!"GROUND".equals(child.landing)&&!"WATER".equals(child.landing))BirthStaging.caption(o.entity(),"HAT".equals(child.landing)?"新生儿落进帽中，被稳稳接住":"新生儿落在地面（这一胎没有放帽）");
        }
        if(b==null||b.cancelled){if(BEFORE_HAT.contains(beat())||attending())jump(null,"brood_gone");return;}
        if(b.complete())return;
        // Nobody to catch yet and the hat could still come down before term: notice a catcher who arrives (a real failure keeps hers bound).
        if(!(receiver instanceof Cabin)&&role(CATCHER)==null&&now%20==0&&b.elapsed<b.duration&&(beat().equals("site")||LABOUR.contains(beat()))
                &&catcher(o.entity(),b) instanceof YukkuriEntity c){
            recast(c);
            // A hat still afloat catches nothing: nobody is bound and the next look is a fresh one.
            if(role(CATCHER)!=null)GameplayLog.event(c,"family","catch duty noticed brood={} mother={} beat={} receiver={}",b.id,o.entity().getUUID(),beat(),receiver.kind());
            if(!beat().equals("site")&&receiver instanceof PlacedHat){jump("sited","catcher_found");return;}
        }
        String before=hold;hold=advance(b);
        // A completed brood no longer has the outlet to read: a held release (outlet_blocked) resumes here on the tick the last child ships.
        if(b.complete())return;
        if(!hold.equals(before))deliveryReadout(hold.isEmpty()?"resumed":beat().startsWith("exit")?"exit_wait":beat().equals("push")
                ?b.elapsed-b.duration>LiveBirthGeometry.emergenceStart(pushing)?"mid_push_hold":"push_hold":"preparation_wait",hold);
    }
    private String advance(FamilyData.Brood b){
        // Read the host's authoritative spot in blocks: vanilla refreshes her world position after her own tick.
        var m=o.entity();Vec3 sample=m.position();
        if(m.getVehicle() instanceof SurfaceHost host)
            sample=host.riders().contains(m.getUUID())?host.riders().local(m.getUUID()).scale(host.frame().unit()):null;
        double moved=motion.sample(m.getVehicle(),sample==null?null:new Vec(sample.x,sample.y,sample.z));
        boolean sited=!"site".equals(beat());
        if(!live){
            if(b.elapsed>=b.duration-200&&BEFORE_HAT.contains(beat())&&sited)return "waiting_for_catcher";
            if(b.elapsed<b.duration||!"drop".equals(beat()))return "";
            if(!o.readyForStemDrop())return "mother_not_ready";
            for(int i=0;i<b.children.size();i++){
                var child=b.children.get(i);
                if(child.born||b.elapsed<b.duration+i*8)continue;
                var at=FamilyGeometry.toWorld(m,ripeFruit(m,b,i));
                // A blocked attachment delays the birth; it never spawns through the ceiling or into a wall.
                if(FamilyData.get(o.level()).birth(b,i,o.level(),at,placedHat(),null)!=null){
                    if(b.incidentSource==null)Performances.play(m,"joy.birth_done",Facts.of(""));
                    else Performances.play(m, "sad.birth_attachment_delayed", Facts.of("")); // the child is already out: "about to give birth" is over
                }
            }
            // Start the existing eight-tick stagger when the mother can release ripe fruit.
            if(!b.complete()&&b.elapsed<b.duration+40){
                b.elapsed++;FamilyData.get(o.level()).setDirty();
            }
            return "";
        }
        if(b.elapsed<b.duration)return o.gestate(b,sited);
        if(!"push".equals(beat()))return BEFORE_HAT.contains(beat())?"waiting_for_catcher":beat().startsWith("exit")?rejection.isEmpty()?"turning_to_exit":rejection:"";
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
            b.elapsed++;if(b.elapsed%200==0)m.life().spendNutrition(1);FamilyData.get(o.level()).setDirty();
            labourBeats(m,++delivery);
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
        if(cabin!=null)GameplayLog.event(m,"family","hat birth exit index={} labour={} animation={} exit_marker={} land_marker={} flight_ticks={} start={} aim={} velocity={}",
                pushing,delivery,LiveBirthGeometry.animationTick(delivery),ClipMarkers.of(cabin.clip()).markers().get("exit"),
                ClipMarkers.of(cabin.clip()).markers().get("land"),nominal.ticks(),at,nominal.aim(),nominal.velocity());
        deliveryReadout("release","spawned",hat);
        BirthStaging.emerge(m,child.position());
        if(pushing>0)m.showReaction("sleepy","",FaceTier.Tier.ofTicks(LiveBirthGeometry.REST)); // later children come easier but tire her more
        else Performances.play(m,"joy.birth_rest",Facts.of(""));
        if(b.complete())o.delivered(b);
        return "";
    }
    /** Labour signs in the lead-in, the calls and soft sounds at the pushes (project original); each fires on one clock tick. */
    private static void labourBeats(YukkuriEntity m,int delivery){
        int prep=LiveBirthGeometry.PREPARATION;
        if(delivery<prep){
            // Restless and nervous: a worried face, beads of sweat, then she settles into place.
            if(delivery==1)Performances.play(m, "sad.birth_nervous", Facts.of(""));if(delivery==prep/2)m.showReaction("surprise","",FaceTier.Tier.SHORT);
            if(delivery%30==12)BirthStaging.sweat(m);if(delivery==prep-4)BirthStaging.settle(m);
            return;
        }
        int index=LiveBirthGeometry.cycleIndex(delivery),strain=LiveBirthGeometry.strain(index),cycle=(int)LiveBirthGeometry.cycleTick(delivery);
        if(cycle==0||cycle==strain+36)m.showReaction("chewing_closed","birth",FaceTier.Tier.SHORT);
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
        return live?"term":"stem_term";
    }
    private String placed(Report r){
        var c=catcher();var hat=catcherHat();var b=brood();
        if(interrupted(r)&&hat==null&&window()>PAUSE)return "regroup"; // the clip was broken off: meet and set it down again
        if(hat==null||b==null){BirthStaging.caption(c,"帽子没能放下（落点不可用），这次改为无垫分娩");return nocatch("place_"+r.detail());}
        receiver=new PlacedHat(hat.getUUID());
        GameplayLog.event(c,"family","catch hat placed brood={} hat={} mother={} kind={} at={} yaw={} motherAt={}",b.id,hat.getUUID(),o.entity().getUUID(),b.kind,
                hat.position(),String.format(Locale.ROOT,"%.1f",hat.getYRot()),o.entity().position());
        BirthStaging.caption(c,"帽子已翻面放在出口前（帽子离开了头顶，成为真实的帽实体），接生者扶住帽沿等待");
        return live?"term":"stem_term";
    }
    private String unloaded(Report r){
        var hat=placedHat();var c=catcher();
        if(hat==null||c==null)return null;
        GameplayLog.event(c,"family","catch cleanup {} hat={} passengers={} result={}",r.done()?"completed":"interrupted",hat.getUUID(),hat.getPassengers().size(),r.detail());
        if(r.done())return "take_hat";
        failed=cleanupWorld();return "rest";
    }
    /** The world a cleanup step is tried in: the young aboard (the nearest one's place) or the catcher's place, the hat's place,
     *  and the signature's time bucket, so a wait for it to change is bounded. */
    private WorldSignature cleanupWorld(){
        var hat=placedHat();var c=catcher();
        if(hat==null||c==null)return null;
        var young=hat.youngPassengers();
        var at=young.stream().map(Entity::position).min(Comparator.comparingDouble(p->p.distanceToSqr(c.position()))).orElse(c.position());
        return WorldSignature.of(at,hat.position(),young.stream().map(Entity::getId).collect(Collectors.toSet()),now());
    }
    private String caption(YukkuriEntity actor,String text){BirthStaging.caption(actor==null?o.entity():actor,text);return null;}
    /** A catcher lost before the hat is down means no catch; during the labour the hat stays the receiver; in the cleanup it ends. */
    @Override protected String onRoleLost(String role){return MOTHER.equals(role)?null:BEFORE_HAT.contains(beat())?nocatch("catcher_lost"):LABOUR.contains(beat())||beat().equals("linger")?beat():null;}
    @Override protected String resume(String saved){return saved.equals("meet")||saved.equals("regroup")?"find":saved;}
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

    /** The mother's place for the term: out of the nest for a helper or a one-body cushion, into her large nest, or home. */
    private Intent site(){
        if(receiver instanceof Cabin)return null;
        var m=o.entity();var care=FamilyNest.care(m);var shelter=m.habitat().shelter();
        BlockPos bed=care!=null?care.getBlockPos():shelter!=null?shelter.bed(m.getUUID()):null;
        var canopy = o.canopyBirth();
        if (canopy != null) return new GoTo("birth_site", m, canopy.stand(), now()+Math.max(NEST_GRACE,toTerm())).facing(canopy.yaw());
        if (o.wildBrood() && care != null && care.canopyNest()) return null;
        if(!live&&receiver instanceof Nest){
            var centre=FamilyNest.largeCentre(m);var brood=brood();
            var support=BedContainer.of(m,bed);
            if(centre!=null&&brood!=null&&support!=null){
                var stand=stemNestStand(m,brood,centre,support);
                if(stand!=null)return new GoTo("birth_site",m,stand.at(),now()+Math.max(NEST_GRACE,toTerm())).facing(stand.yaw());
            }
        }
        boolean helped=receiver instanceof PlacedHat&&catcher()!=null&&!self(),cushion=live&&care!=null&&!care.largeNest();
        Vec3 target=null;
        if((helped||cushion)&&bed!=null){if(m.distanceToSqr(Vec3.atBottomCenterOf(bed))<=4)target=leaveNest(m,bed,helped?"catcher":"one_body_cushion_nest");}
        else if(o.nestStand()!=null){
            target=FamilyNest.restPosition(m,o.nestStand());
            if(target==null&&receiver instanceof Nest)target=FamilyNest.bedMiddle(m,o.nestStand());
        }
        if(target==null)return null;
        return new GoTo("birth_site",m,target,now()+(live?Math.max(PAUSE,toTerm()):Math.max(NEST_GRACE,toTerm())));
    }
    boolean anchorsMother(){
        var b=brood();
        return !live&&b!=null&&!b.cancelled&&!b.complete();
    }

    /** Recheck the delivery stand after a genuine interruption or a receiver change. */
    private Intent stemSite(){
        var m=o.entity();
        var hat=placedHat();var c=catcher();
        if(hat==null||c==null)return receiver instanceof Nest ? site() : null;
        if(self())return null;
        if(meeting!=null){
            var stand=meeting.site();
            var aligned=HatGeometry.catchPose(m,brood(),c,HatGeometry.Role.HELPER,stand.a(),stand.yawA());
            if(SurfaceApproach.supported(m,stand.a())&&aligned.at().distanceToSqr(hat.position())<.01)
                return new GoTo("stem_drop_site",m,stand.a(),now()+NEST_GRACE).around(c).facing(stand.yawA());
        }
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
    static Vec3 ripeFruit(YukkuriEntity mother,FamilyData.Brood brood,int index){
        var child=brood.children.get(index);
        return FamilyGeometry.childBase(brood.children.size(),index,1,mother.growthScale(),brood.variation,
                mother.getVariant(),child.variant,GrowthSize.physicalBirth(brood.kind,child));
    }

    private record StemStand(Vec3 at,float yaw,double error,double span,double tossSpan,double axisLength){}

    /** Centre the full-size fruit row on a long diagonal of the rounded square. Only the mother's stand is moved. */
    private static StemStand stemNestStand(YukkuriEntity mother,FamilyData.Brood brood,Vec3 centre,BedContainer support){
        var bed=NestResting.LARGE;
        double halfAxis=(bed.half()-bed.corner())*Math.sqrt(2)+bed.corner();
        var local=new ArrayList<Vec3>();
        var widths=new ArrayList<Double>();
        for(int i=0;i<brood.children.size();i++){
            local.add(ripeFruit(mother,brood,i));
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
        if(best!=null)GameplayLog.event(mother,"family","stem site facing yaw={} fruits={} stand={} centre={} rowSpan={} tossSpan={} supportAxis={} centringError={}",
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
    private static Vec3 leaveNest(YukkuriEntity m,BlockPos bed,String why){
        for(var side:Direction.Plane.HORIZONTAL){
            var at=SurfaceApproach.floor(m,Vec3.atBottomCenterOf(bed.relative(side,3)));
            if(at!=null&&SurfaceApproach.supported(m,at)&&m.life().reachable(BlockPos.containing(at),false)){
                GameplayLog.event(m,"family","near-term leave nest target={} reason={}",at,why);return at;
            }
        }
        GameplayLog.limited(m,"family","nest_exit_blocked",200,"near-term nest exit blocked nest={}",bed);
        return null;
    }
    /** The two stands of the meeting: her place (where she is, else up to three blocks round) and the catcher's beside the hat. */
    private Rendezvous meet(){
        var m=o.entity();var c=catcher();var b=brood();
        if(c==null||b==null||self())return null;
        int checked=0,routes=0;String why="no_floor";
        for(int radius=0;radius<=3&&routes<12;radius++)for(int side=0;side<(radius==0?1:8)&&routes<12;side++){
            double angle=side*Math.PI/4;
            var at=radius==0?m.position():SurfaceApproach.floor(m,m.position().add(Math.cos(angle)*radius,0,Math.sin(angle)*radius));
            if(at==null)continue;
            for(float turn:TURNS){
                checked++;float yaw=SurfaceApproach.yaw(at,c.position())+turn;
                var pose=HatGeometry.catchPose(m,b,c,HatGeometry.Role.HELPER,at,yaw);var stand=HatGeometry.stand(pose,c);
                var helper=stand.at();long now=now();excluded.removeIf(e->e.until()<=now);
                why=excluded.stream().anyMatch(e->e.mother().distanceToSqr(at)<.5625&&e.helper().distanceToSqr(helper)<.5625)?"excluded":refusal(m,c,b,at,pose,stand);
                if(why!=null)continue;
                if(routes++>=12)break;
                if((radius==0||SurfaceApproach.canApproach(m,at))&&SurfaceApproach.canApproach(c,stand.at())){
                    GameplayLog.event(c,"family","catch site selected brood={} mother={} station={} yaw={} helper={} checked={}",b.id,m.getUUID(),at,yaw,stand.at(),checked);
                    return new Rendezvous(m,c,new Rendezvous.Site(at,yaw,stand.at(),stand.yaw()),now()+window());
                }
                why="route";
            }
        }
        GameplayLog.event(c,"family","catch site search failed brood={} reason={} checked={}",b.id,why,checked);
        return null;
    }
    /** Why this meeting would not work, or null: both bodies supported, their footprints apart (hers with the full belly's front),
     *  the brim off her footprint (the catcher's stand lies outside it by construction) and clear of blocks. */
    private String refusal(YukkuriEntity m,YukkuriEntity c,FamilyData.Brood b,Vec3 at,HatGeometry.Pose pose,HatGeometry.Stand stand){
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
    /** The catcher's own hat, set down before the outlet (or under the stem) from the authored stand, at the clip's release marker. */
    private Intent placeHat(){
        var m=o.entity();var c=catcher();var b=brood();
        if(c==null||b==null)return null;
        var role=self()?HatGeometry.Role.SELF:HatGeometry.Role.HELPER;var prop=new HatProp(c,self());
        var from=m.position();var pose=HatGeometry.catchPose(m,b,c,role,from,m.yBodyRot);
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
        return new GoTo("place_hat",c,self()?from:stand.at(),now()+Math.max(40,window())).around(self()?null:m)
                .facing(self()?Float.NaN:stand.yaw()).until(prop::deployed).then(()->{
                    // Where she stands and faces on arrival (a walk turns her), not where she stood when the walk was planned.
                    var put=walked?HatGeometry.catchPose(m,b,c,role,m.position(),m.yBodyRot):pose;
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
                return new GoTo("attend",c,spot,now()+NEST_GRACE).around(m).facing(SurfaceApproach.yaw(spot,LiveBirthGeometry.position(m,0)));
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
        @Override public boolean unloads(){return false;}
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
        @Override public List<Method> methods(){return stands;}
        private final class From implements Method {
            private final int index;
            private final HatGeometry.Stand stand;
            private Vec3 at;
            private boolean acted;
            private From(int index,HatGeometry.Stand stand){this.index=index;this.stand=stand;}
            @Override public String id(){return "stand_"+index;}
            @Override public Feasibility applicable(){
                if((at=SurfaceApproach.floor(c,stand.at()))==null)return Feasibility.of(Reason.NO_SUPPORT,0,"no_floor");
                // Only a stand the braid or the mouth reaches the hat from (TakeProp asks the same of the body there).
                return ContactGeometry.reachesFrom(c,at,hat)?Feasibility.pass():Feasibility.of(Reason.NO_CONTACT,0,"out_of_reach");
            }
            @Override public Set<Reason> reduces(){return Set.of(Reason.NO_PATH,Reason.NO_PROGRESS,Reason.NO_CONTACT,Reason.NO_SUPPORT);}
            @Override public Step next(){
                if(!SurfaceApproach.arrived(c,at)){acted=false;return new Step.Do(new Walk(at));}
                if(!GoTo.at(c,at,stand.yaw())){acted=false;return new Step.Do(new Face(stand.yaw()));}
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
        if(at.distanceTo(LiveBirthGeometry.position(o.entity(),0))<ONLOOKER_CLEAR)return false;
        var c=catcher();
        if(c!=null&&c!=o.entity()&&at.distanceTo(c.position())<ONLOOKER_CLEAR)return false;
        var hat=placedHat();
        return hat==null||at.distanceTo(hat.position())>=ONLOOKER_CLEAR+hat.getBbWidth()/2;
    }
    /** The newest landing while its greeting lasts (80 ticks, project original). */
    Welcome welcome(long now){return welcome!=null&&now-welcome.tick()<=80?welcome:null;}
    /** Ticks left of the postpartum rest (the belly's last shrink reads it). */
    int recoveryLeft(){return live&&"linger".equals(beat())?(int)Math.max(0,LiveBirthGeometry.RECOVERY-(now()-beatTick())):0;}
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
    /** The catcher watches: her while it waits beside her for labour and through the labour, the young in the linger after it
     *  and in the waits of the cleanup. */
    boolean watching(){return attending()||"hat_wait".equals(beat())||"linger".equals(beat())||"rest".equals(beat());}
    /** The one point a watching catcher looks at (FamilyLife.watchBirth) and so turns to (Attend): her outlet until the labour
     *  is over, then the young in the hat. */
    Vec3 watchPoint(){var hat=attending()?null:placedHat();return hat!=null?hat.position():LiveBirthGeometry.position(o.entity(),0);}
    String describe(){return "beat="+beat()+" receiver="+receiver.kind()+" roles="+roles().keySet()+" hold="+hold;}
    private int firstUnborn(){var b=brood();int next=0;while(b!=null&&next<b.children.size()-1&&b.children.get(next).born)next++;return next;}
    private int toTerm(){var b=brood();return b==null?0:Math.max(0,b.duration-b.elapsed);}
    /** Labour is near enough for the hat to come off: the clip sets it down (PlaceProp's own release tick) by term, or for a
     *  stem by the hold 200 ticks before it (advance), so the labour does not wait on the hat nor the hat long on the ground. */
    private boolean labourNear(){
        int release=new PlaceProp(new HatProp(catcher(),self()),o.entity().position(),0).releaseTicks();
        return toTerm()<=(live?0:200)+release;
    }
    /** Ticks left of the one placement window (the rest of the gestation plus CATCH_WAIT), fixed the first time it is asked. */
    private int window(){if(windowEnd==0)windowEnd=now()+toTerm()+CATCH_WAIT;return (int)Math.max(1,windowEnd-now());}
    private int cleanupLeft(){return (int)Math.max(1,cleanupEnd-now());}
    private static boolean interrupted(Report r){return r.verdict()==Report.Verdict.INTERRUPTED;}
    /** The hat the catcher has set down near the mother, found by its owner (also after the catcher herself is lost). */
    private PlacedHatEntity catcherHat(){
        var id=role(CATCHER);
        return id==null?null:o.level().getEntitiesOfClass(PlacedHatEntity.class,o.entity().getBoundingBox().inflate(8),h->h.catches()&&id.equals(h.ownerYukkuri())).stream().findFirst().orElse(null);
    }
    private int pushTicks(){var b=brood();return b==null?1:Math.max(1,b.duration+LiveBirthGeometry.birthTick(pushing)-b.elapsed)+NEST_GRACE+CATCH_WAIT;}
    private long now(){return o.level().getGameTime();}
}
