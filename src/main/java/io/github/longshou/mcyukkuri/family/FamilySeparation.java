package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.shop.ShopRegistry;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** Loaded server time, independent of goal interruptions. Genealogy remains in FamilyData. */
final class FamilySeparation {
    enum Reunion { SIGHT, COMFORT_CONTACT, HEADCOUNT }

    private final FamilyLife o;
    private final KinAbsence absence;
    private final Headcount count;
    Headcount headcount() { return count; }
    private boolean lost, desperate, lostCryPending;
    private int lostCryClock;
    /** Child separation clock, farthest gap seen, danger flag, and whether the last reunion was strong enough for tears. */
    private int lostTicks;
    private double lostMaxDist;
    private boolean lostDanger, lastReunionTeary;
    private UUID lastReunionPeer;
    private long lastReunionAt = -1;
    private long lastReunionSpokenAt = Long.MIN_VALUE / 2;
    private KinReunion.ChildLostStage lastLostStage = KinReunion.ChildLostStage.PLAY;
    private int hungerDecision;
    /** Loaded ticks spent away from the home it has (none before it has one), and the tick it last came home after a real absence
     *  (transient; kin at home welcome it). */
    private int away;
    private long cameHome=-1;
    /** An absence shorter than this (30 s, project design) is a step out of the door, not a homecoming. */
    private static final int ABSENCE=600;
    long cameHome(){return cameHome;}
    boolean lastReunionTeary(){return lastReunionTeary;}
    /** Whether the current or just-closed separation with {@code peer} warrants tears. */
    boolean reunionTeary(UUID peer) {
        if (peer == null) return false;
        var e = o.entity();
        var episode = count.existing(peer);
        if (episode != null) {
            long apart = Math.max(episode.worry, o.call().callingTicks(peer));
            var found = o.level().getEntity(peer);
            double dist = found instanceof YukkuriEntity other ? Math.max(episode.maxDistance, e.distanceTo(other)) : episode.maxDistance;
            boolean danger = episode.danger || inDanger(e) || found instanceof YukkuriEntity other && inDanger(other);
            return KinReunion.tearyReunion(KinReunion.reunionRelief(apart, dist, danger, e.life().personality().attachment()));
        }
        if (lost && java.util.Arrays.asList(o.caregiverIds()).contains(peer)) {
            var found = o.level().getEntity(peer);
            double dist = found instanceof YukkuriEntity other ? Math.max(lostMaxDist, e.distanceTo(other)) : lostMaxDist;
            boolean danger = lostDanger || inDanger(e) || found instanceof YukkuriEntity other && inDanger(other);
            return KinReunion.tearyReunion(KinReunion.reunionRelief(lostTicks, dist, danger, e.life().personality().attachment()));
        }
        return lastReunionTeary && (lastReunionPeer == null || peer.equals(lastReunionPeer)) && o.level().getGameTime() - lastReunionAt <= 400;
    }
    FamilySeparation(FamilyLife owner){o=owner;absence=new KinAbsence(owner);count=new Headcount(owner);}
    KinAbsence absence(){return absence;}
    boolean emergencyForaging(){return desperate&&o.needsMash()&&o.entity().life().nutrition()<10&&!o.awaitingLanding();}
    String describe(){return "lost="+lost+" children="+count.describe()+" limit="+searchLimit()+" absence="+absence.describe()+" emergencyFood="+emergencyForaging();}
    /** This dependant's own previous-tick lost state, read only by its own KinAbsence for the one reunion beat. */
    boolean selfLostLastTick(){return lost;}
    boolean isLost(){return lost;}
    /** The tick this dependant, lost, saw a caregiver again (long ago: never); for a while after it runs to her. */
    private long regainedAt=Long.MIN_VALUE/2;
    private static final int REGAINED=200;
    boolean justFound(){return o.level().getGameTime()-regainedAt<=REGAINED;}
    void together(){regainedAt=Long.MIN_VALUE/2;}

    /** Where it was seen last, while that is near enough to go and look there. */
    Vec3 lastSeen(UUID id) {
        var at = remembered(id);
        return at != null && FamilyLife.withinSearch(o.entity(), at) ? at : null;
    }

    /** Where it was seen last, however far off that is; null once she has looked there. */
    Vec3 remembered(UUID id) {
        return count.waypointTick(id) < 0 ? null : count.memory().entry(id).lastPos();
    }

    /** She has lost it and has not given it up yet: neither in her sight nor in any company or home she knows of. */
    boolean misses(UUID id) {
        var episode = count.existing(id);
        var a = count.assess(id);
        return count.searchingAllowed(id) && count.memory().local(count.memory().entry(id)) && !a.visible() && !a.company()
                && (episode == null || episode.worry < searchLimit());
    }

    /** She misses it, and where she saw it last tells her nothing more: she looks for it wherever else it may be. */
    boolean looksOn(UUID id) { return misses(id) && (remembered(id) == null || lastSeen(id) != null); }

    /** One of her young is missing right now. */
    boolean missesYoung() { return count.roster().stream().anyMatch(id -> misses(id) && !count.assess(id).remembered()); }

    /** The worry over a missing young is on her, whatever she does meanwhile; it lasts as long as she would look for it. */
    boolean worries() {
        return o.adult() && count.roster().stream().map(count::existing)
                .anyMatch(e -> e != null && e.worry > 0 && e.worry < searchLimit() && !e.dismissed);
    }

    /**
     * Where she looks next for one that is not where she saw it last ({@link FamilyDutyMath#searchPlace}): on the way it went, about
     * there, and at home. A place with no way to it is passed over; where there is no other she calls from where she stands.
     */
    Vec3 nextPlace(UUID id) {
        var e = o.entity();
        var p = e.life().personality();
        var seen = count.memory().entry(id);
        var episode = count.episode(id);
        int fan = FamilyDutyMath.searchWaypoints(p.attachment(), p.selfControl());
        double radius = FamilyDutyMath.searchRadius(KinAbsence.SEARCH_RADIUS, episode.worry, searchLimit(), p.exploreMultiplier());
        double reach = Math.max(FamilyLife.FAMILY_SEARCH_RANGE, radius);
        for (int tried = 0; tried <= fan; tried++) {
            int idx = episode.places + tried;
            var offset = FamilyDutyMath.searchPlace(seen.heading(), idx, fan, FamilyDutyMath.searchSpread(p.intelligence()), radius);
            var at = offset == null ? FamilyProvision.entranceStand(e) : SurfaceApproach.floor(e, seen.lastPos().add(offset[0], 0, offset[1]));
            if (at != null && FamilyLife.withinSearch(e, at, reach) && SurfaceApproach.canApproach(e, at)) {
                // Keep pointing at this waypoint until the parent actually checks or fails it, so mid-walk interruption resumes here.
                episode.places = idx;
                return at;
            }
        }
        return e.position();
    }

    void advancePlace(UUID id) {
        count.episode(id).places++;
    }

    void searchedLastSight(UUID id) {
        count.checked(id, count.waypointTick(id));
    }

    private int searchLimit(){
        var p=o.entity().life().personality();
        int children=count.roster().size();
        return Math.clamp(2400+60*p.friendliness()+40*p.selfControl()+20*p.boldness()-600*Math.max(0,children-1),1200,14400);
    }
    /** Her pull to a child she sees behind glass: how far, how distressed and how long apart it is, moved by her own temperament. */
    private double glassUrgency(YukkuriEntity child){
        var e=o.entity();var p=e.life().personality();
        double distress=GlassReunionMath.distress(child.mind().unease(),child.isPanicking(),child.life().nutrition());
        return GlassReunionMath.urgency(e.distanceTo(child),distress,count.glassTicks(child.getUUID()),
                p.attachment(),p.friendliness(),p.selfControl());
    }
    /** The same evidence admits an initial search or a vigil reached during an existing search. */
    FamilySearchPolicy.Admission admission(UUID id, YukkuriEntity child, boolean holdsWatch) {
        return count.assess(id).admit(holdsWatch, () -> glassUrgency(child),
                () -> o.entity().life().reachable(child.blockPosition(), false));
    }
    /** Within 8 blocks and in sight, or both inside the same home or nest (its walls and floors break sight, not the family), or nest-mates within 3 blocks. */
    static boolean near(YukkuriEntity a,YukkuriEntity b){
        var home=a.habitat().shelter();
        return a.level()==b.level()&&a.distanceToSqr(b)<=64&&(a.hasLineOfSight(b)||home!=null&&home==b.habitat().shelter()
                &&home.holds(a)&&home.holds(b)||FamilyNest.hears(a,b));
    }
    void dismissAtGlass(YukkuriEntity child,String reason){
        var id=child.getUUID();
        var episode = count.episode(id);
        episode.worry = episode.glass = 0;
        episode.dismissed = true;
        GameplayLog.event(o.entity(),"family","parent dismissed child={} reason={} child_recognition=retained",id,reason);
    }
    /** Within the reach of a young's own comfort band of its home's door. */
    private static boolean nearHome(YukkuriEntity e){
        var door=FamilyProvision.entrance(e);
        return door!=null&&e.distanceToSqr(Vec3.atBottomCenterOf(door))<=KinSightingMath.HOME_NEAR*KinSightingMath.HOME_NEAR;
    }
    /** In its nest, on its canopy predator nest tree, inside its own home, or a shop stock animal inside its pet shop pen. */
    static boolean atHome(YukkuriEntity e){
        var home=e.habitat().shelter();
        if (FamilyNest.atAssignedNest(e)||e.predator().atNestTree()||home!=null&&home.holds(e)) return true;
        return e.status().identity()==Identity.STOCK && e.level() instanceof ServerLevel level
                && ShopRegistry.get(level).shopAt(level, e.position())!=null;
    }
    private void pressure(float perSecond,float ceiling,String cause){
        o.entity().mind().add(Math.max(0,Math.min(perSecond,ceiling-o.entity().mind().unease())),cause);
    }
    static boolean inDanger(YukkuriEntity e) {
        return e.isPanicking() || e.mind().feeling().terrified()
                || e.status().reactions().threat().stage() != ThreatReaction.Stage.NONE
                || e.status().reactions().threat().holdingStance()
                || e.body().condition().hasSkinOrBurnDamage() || e.hurtTime > 0;
    }
    /** The parent found its child during search or headcount. Comfort already owns the receiving pose. */
    void reunited(YukkuriEntity child,Reunion via){
        var e=o.entity();
        var episode=count.existing(child.getUUID());
        long apartTicks=Math.max(episode==null?0:episode.worry,o.call().callingTicks(child.getUUID()));
        double distNow=e.distanceTo(child);
        double maxDist=Math.max(episode==null?0:episode.maxDistance,distNow);
        boolean danger=(episode!=null&&episode.danger)||inDanger(e)||inDanger(child);
        if (!count.close(child.getUUID())) return;
        float relief=KinReunion.reunionRelief(apartTicks,maxDist,danger,e.life().personality().attachment());
        boolean teary=KinReunion.tearyReunion(relief)||child.family().reunionTeary(e);
        lastReunionTeary=teary;
        lastReunionPeer=child.getUUID();
        lastReunionAt=o.level().getGameTime();
        o.call().found(child.getUUID());
        String line=KinReunion.reunionEvent(teary,false);
        if(via!=Reunion.COMFORT_CONTACT)Performances.play(e, "joy.child_found", Facts.of(line).band(teary?"missed":"").to(child));
        BirthStaging.affection(e);
        GameplayLog.event(e,"family","child search reunited child={} distance={} maxDist={} apart={} danger={} relief={} teary={} line={} via={}",child.getUUID(),
                Math.round(distNow*100)/100.0,Math.round(maxDist*100)/100.0,apartTicks,danger,Math.round(relief*100)/100.0,teary,line,via);
    }
    void tick(){
        if(o.entity().tickCount%20!=0)return;
        var e=o.entity();var p=e.life().personality();
        absence.observe();
        if(o.needsMash()&&!o.awaitingLanding()){
            if(e.life().nutrition()>=10){desperate=false;hungerDecision=0;}
            else if((hungerDecision-=20)<=0){
                hungerDecision=1200;
                float score=.55f*p.boldness()+.30f*p.intelligence()+.15f*(100-p.selfControl());
                desperate=score>=45;
                Performances.play(e, "sad.infant_starvation", Facts.of("hungry_stranded").band(desperate?"desperate":"afraid").tone(desperate?"proud":"timid"));
                BirthStaging.caption(e,desperate?"饿极了，离开窝边自己寻找食物":"饿极了仍不敢独自找食物，继续呼唤亲油");
                GameplayLog.event(e,"family","infant starvation decision accepted={} score={} threshold=45 nutrition={}",desperate,score,e.life().nutrition());
            }
        }else desperate=false;
        if(atHome(e)){
            if(away>=ABSENCE){cameHome=o.level().getGameTime();GameplayLog.event(e,"family","came home away={} home={}",away,e.habitat().shelter()==null?null:e.habitat().shelter().getBlockPos());
                e.species().countChildren();}
            away=0;
        }else if(FamilyNest.care(e)!=null||e.habitat().shelter()!=null)away=Math.min(away+20,1_000_000);
        boolean eligible=!o.adult()&&!o.subadult()&&!o.awaitingLanding()&&(o.mother()!=null||o.father()!=null);
        var action=KinReunion.lostAction(eligible,Senses.awake(e));
        // Sleep pauses being lost instead of forgetting it: no pressure while asleep, no second cry on wake, reunions stay intact.
        // Only the lost-state block is guarded so FamilyNest.tick still runs, and time asleep counts toward real absence.
        if (action == KinReunion.LostAction.PAUSE) {
            lostTicks = KinReunion.advanceLostWhileAsleep(lost, lostTicks);
        } else {
            boolean wasLost=lost;lost=false;
            if(action==KinReunion.LostAction.EVALUATE){
            boolean nearby=false,sameNest=false,expectsParent=false,nearHome=nearHome(e);
            double farthest=0;
            for(UUID id:o.caregiverIds())if(id!=null){
                // One it never perceived does not exist for it: it does not miss her and does not cry for her.
                if(absence.unknown(id))continue;
                // Its own memory only: one it last saw at (or going into) the home it stands at or near is where it is, so it is not lost.
                expectsParent|=KinSightingMath.expectsAway(absence.gone(id),absence.placedAtHome(id),nearHome);
                var seen=absence.point(id);
                if(seen!=null)farthest=Math.max(farthest,e.position().distanceTo(seen));
                if(o.level().getEntity(id) instanceof YukkuriEntity parent&&parent.isAlive()&&!parent.body().dying()){
                    nearby|=KinReunion.nearby(near(e,parent),absence.present(id),count.assess(id).remembered());sameNest|=FamilyNest.sameNest(e,parent);
                }
            }
            boolean rawLost=KinReunion.lost(expectsParent,nearby,atHome(e),o.tether().waiting(),e.predator().practisingFirstFlight(),
                    e.expedition().active(),e.expedition().separated());
            int grace=KinReunion.childLostGrace(p.attachment(),p.boldness(),p.selfControl());
            int hadLostTicks=lostTicks;
            double hadMaxDist=lostMaxDist;
            boolean hadDanger=lostDanger;
            Vec3 lastParentAt=null;
            for(UUID id:o.caregiverIds())if(id!=null&&!absence.unknown(id)){
                var seen=absence.point(id);
                if(seen!=null&&(lastParentAt==null||e.position().distanceToSqr(seen)<e.position().distanceToSqr(lastParentAt)))lastParentAt=seen;
            }
            if(rawLost){
                lostTicks=Math.min(lostTicks+20,1_000_000);
                lostMaxDist=Math.max(lostMaxDist,farthest);
                lostDanger|=inDanger(e);
                lost=lostTicks>=grace;
            }else{
                lostTicks=0;lostMaxDist=0;lostDanger=false;
            }
            var lostStage=KinReunion.childLostStage(lostTicks,grace,p.attachment(),p.boldness(),p.selfControl(),o.stage()==FamilyLife.Stage.BABY);
            if(lostStage==KinReunion.ChildLostStage.NOTICE&&lastLostStage==KinReunion.ChildLostStage.PLAY&&Senses.awake(e)&&!e.grieving()&&!o.disowned()){
                e.showReaction("confused_small","",FaceRules.Tier.MEDIUM);
                if(lastParentAt!=null)e.getLookControl().setLookAt(lastParentAt.x,lastParentAt.y+.3,lastParentAt.z,30,30);
                GameplayLog.event(e,"family","child separation notice apart={} grace={}",lostTicks,grace);
            }
            lastLostStage=lostStage;
            if(lost)pressure(.2f,KinReunion.lostParentCeiling(p.boldness()),"lost_parent");
            else if(o.stage()==FamilyLife.Stage.BABY&&!sameNest)pressure(.07f,KinReunion.separateNestCeiling(p.selfControl()),"separate_nest");
            // A child driven out of the family neither cries for her nor greets her: the turn from lost to not expecting her is no reunion.
            // Nor is a parent's death, returning home alone, or waiting: joy.family_reunion plays only when a living caregiver is actually near.
            boolean hiding = e.status().reactions().threat().hiding() || e.status().reactions().threat().stage() != ThreatReaction.Stage.NONE;
            long sinceSpoken = o.level().getGameTime() - lastReunionSpokenAt;
            if (!lost && wasLost && sinceSpoken >= KinReunion.REUNION_COOLDOWN) e.clearSpeechMatter("spotted:child_sees_parent");
            if (!lost) {
                lostCryPending = false;
                lostCryClock = 0;
            } else if (lostCryPending && !hiding && !e.grieving() && !o.disowned()) {
                lostCryPending = false;
                lostCryClock = io.github.longshou.mcyukkuri.mind.Loneliness.callInterval(p.temperament(), e.mind().aloneness());
                var facts = Facts.of("lost_parent").whenSpoken(spoken -> {
                    if (!spoken) return;
                    Headcount.cry(e);
                    o.call().cried();
                });
                if (e.expedition().separated()) Performances.play(e, "fear.explore_lost", facts.stage("young"));
                else Performances.play(e, "sad.child_lost", facts);
                BirthStaging.tears(e);
            } else if (lost == wasLost && !hiding && !e.grieving() && !o.disowned()
                    && !e.mind().nonYukkuri() && !e.isPassenger() && !e.life().hasUrgentNeed()) {
                // Repeat lost cries calmly at a trait- and loneliness-driven pace so a parent within earshot can hear and come back.
                if (lostCryClock > 0) lostCryClock -= 20;
                else if (e.quiet()) {
                    lostCryClock = io.github.longshou.mcyukkuri.mind.Loneliness.callInterval(p.temperament(), e.mind().aloneness());
                    var facts = Facts.of("lost_parent").whenSpoken(spoken -> {
                        if (!spoken) return;
                        Headcount.cry(e);
                        o.call().cried();
                    });
                    if (e.expedition().separated()) Performances.play(e, "fear.explore_lost", facts.stage("young"));
                    else Performances.play(e, "sad.child_lost", facts);
                    BirthStaging.tears(e);
                }
            }
            if(lost!=wasLost&&!e.grieving()&&!o.disowned()){
                if(lost){
                    lostCryClock = io.github.longshou.mcyukkuri.mind.Loneliness.callInterval(p.temperament(), e.mind().aloneness());
                    Vec3 braveGoal=null;
                    if(lostStage==KinReunion.ChildLostStage.BRAVE_HOME&&!e.expedition().separated()){
                        braveGoal=FamilyProvision.entranceStand(e);
                        if(braveGoal==null)braveGoal=lastParentAt;
                    }
                    if(o.startBraveHome(braveGoal)){
                        if (hiding) lostCryPending = true;
                        else e.speakResolved("child_lost_brave",2,spoken->{if(spoken){Headcount.cry(e);o.call().cried();}});
                        GameplayLog.event(e,"family","child separation lost=true stage=BRAVE_HOME apart={} grace={} boldness={} selfControl={} attachment={}",
                                lostTicks,grace,p.boldness(),p.selfControl(),p.attachment());
                    }else if (hiding) {
                        lostCryPending = true;
                    } else {
                        var facts = Facts.of("lost_parent").whenSpoken(spoken -> {
                            if (!spoken) return;
                            Headcount.cry(e);
                            o.call().cried();
                        });
                        if (e.expedition().separated()) Performances.play(e, "fear.explore_lost", facts.stage("young"));
                        else Performances.play(e, "sad.child_lost", facts);
                        BirthStaging.tears(e);
                        GameplayLog.event(e,"family","child separation lost=true stage=CRY apart={} grace={} unease={} boldness={} sameNest={} nearby={}",lostTicks,grace,e.mind().unease(),p.boldness(),sameNest,nearby);
                    }
                }else{
                    boolean real = KinReunion.isRealReunion(hadLostTicks, hadMaxDist, hadDanger || inDanger(e), hiding);
                    if(nearby&&!e.isPanicking()&&real&&sinceSpoken>=KinReunion.REUNION_COOLDOWN){
                        float relief=KinReunion.reunionRelief(hadLostTicks,hadMaxDist,hadDanger||inDanger(e),p.attachment());
                        boolean teary=KinReunion.tearyReunion(relief);
                        lastReunionTeary=teary;
                        lastReunionPeer=null;
                        lastReunionAt=o.level().getGameTime();
                        lastReunionSpokenAt=lastReunionAt;
                        regainedAt=o.level().getGameTime();
                        Performances.play(e,"joy.family_reunion",Facts.of(teary?"child_sees_parent":"").band(teary?"missed":""));
                        BirthStaging.affection(e);
                        GameplayLog.event(e,"family","child separation lost=false apart={} maxDist={} danger={} relief={} teary={} unease={} boldness={} sameNest={} nearby={}",hadLostTicks,Math.round(hadMaxDist*100)/100.0,hadDanger,Math.round(relief*100)/100.0,teary,e.mind().unease(),p.boldness(),sameNest,nearby);
                    } else if (nearby && !hiding) {
                        regainedAt=o.level().getGameTime();
                    }
                }
            }
        }else{lostTicks=0;lostMaxDist=0;lostDanger=false;lostCryClock=0;lastLostStage=KinReunion.ChildLostStage.PLAY;}
        }
        if (o.adult() && Senses.awake(e) && !e.inert()) checkYoung(e);
        FamilyNest.tick(e);
    }

    private void checkYoung(YukkuriEntity e) {
        // An active land search or vigil owns contact. A child can also come back after that task ended.
        if (!e.isPassenger() && !o.searchingChild()) count.meet();
        for (var id : count.roster()) {
            var episode = count.existing(id);
            var a = count.assess(id);
            if (episode != null && episode.dismissed) {
                if (a.sight() != Sight.Line.CLEAR || !e.life().reachable(count.lastSeen(id), false)) continue;
                episode.dismissed = false;
                GameplayLog.event(e, "family", "glass search reopened child={} reason=clear_route", id);
            }
            if (a.sight() == Sight.Line.GLASS && !e.life().reachable(count.lastSeen(id), false)) count.episode(id).glass += 20;
            else if (episode != null && (a.visible() || !a.remembered())) episode.glass = 0;
            if (a.settled()) {
                e.clearSpeechMatter("child_search:" + id);
                if (episode != null) episode.worry = 0;
                continue;
            }
            if ((episode == null || episode.worry == 0) && o.calmAtHome(id)) continue;
            // Either parent searches as long as this lasts. The father only stops then; the mother feels it and gives the young up.
            if (!count.memory().entry(id).maternal()) {
                count.episode(id).worry += 20;
                continue;
            }
            episode = count.existing(id);
            if ((episode == null || episode.worry == 0) && o.checkingInitialSearch(id)) continue;
            episode = count.episode(id);
            episode.worry += 20;
            var knownAt = count.memory().entry(id).lastPos();
            if (knownAt != null) episode.maxDistance = Math.max(episode.maxDistance, e.position().distanceTo(knownAt));
            if (inDanger(e)) episode.danger = true;
            pressure(.12f, e.settlement().society().slave() ? MindLife.UNEASY : e.mind().breakpoint() - 10, "missing_child");
            if (episode.worry == 20) {
                if (!e.speechMatterOpened("child_search:" + id, 1)
                        && Performances.play(e, "sad.child_search_start", Facts.of("child_call_ask")))
                    e.openSpeechMatter("child_search:" + id, 1);
                var known = count.memory().entry(id);
                GameplayLog.event(e, "family", "child search clock started child={} limit={} age={} emptied={} seen={}", id, searchLimit(),
                        known.age(o.level().getGameTime()), count.memory().vacant(id), known.observation());
            }
            if (episode.worry >= searchLimit() && !o.glass().tracks(id)) {
                e.clearSpeechMatter("child_search:" + id);
                // The decision depends only on this absence. A present body also needs household cleanup.
                if (o.level().getEntity(id) instanceof YukkuriEntity child && child.isAlive())
                    Bonds.sever(o.level(), e.getUUID(), e, child, "search_abandoned");
                else FamilyData.get(o.level()).dismissChild(e, id, "search_abandoned");
                Performances.play(e, "sad.search_abandoned", Facts.of("give_up_search_abandon"));
                BirthStaging.caption(e,"搜寻太久，母油放弃寻找；断亲是双方的，孩子也不再认母油");
                if (o.searchingFor(id)) o.stop();
            }
        }
    }
    void save(CompoundTag tag){
        tag.putBoolean("EmergencyForaging", desperate);
        tag.putInt("HungerDecision", hungerDecision);
        count.save(tag);
        absence.save(tag);
    }
    void load(CompoundTag tag){
        count.load(tag);
        desperate=tag.getBoolean("EmergencyForaging");hungerDecision=Math.clamp(tag.getInt("HungerDecision"),0,1200);lost=false;lostTicks=0;lostMaxDist=0;lostDanger=false;lastLostStage=KinReunion.ChildLostStage.PLAY;
        absence.load(tag);
    }
}
