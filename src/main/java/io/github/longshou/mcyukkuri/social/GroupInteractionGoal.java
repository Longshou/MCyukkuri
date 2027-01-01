package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Stagger;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Choice;

import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.CareScan;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.PairingWish;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.headwear.ShellLife;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.SettlementSociety;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** A shared, transient bout reserves both live participants. Reload cancels it, preserving cooldown. */
public final class GroupInteractionGoal {
    private enum Kind { SUMO, BULLY, PROTECT, CONTEST }
    /** A bout nobody ticks (its goal never took the body) ends at this age in game ticks. */
    private static final int STALE = 540;
    private static final class Bout {
        final YukkuriEntity first, second;
        final Kind kind;
        YukkuriEntity protectedPeer;
        Contest contest;
        /** The shoving match of a friendly sumo; a contest settled by one keeps its own. */
        Tussle tussle;
        Tussle tussle() { return contest == null ? tussle : contest.tussle(); }
        long created;
        int ticks, contactTicks;
        boolean ended;
        /** The bout opens without the shared reaction (a contest or a keepsake snatch plays its own beats). */
        boolean silent;
        Choice rule = Choice.ALLOW;
        Bout(YukkuriEntity first, YukkuriEntity second, Kind kind) {
            this.first=first;this.second=second;this.kind=kind;
            if(kind==Kind.SUMO)tussle=new Tussle(first,second);
        }
    }
    private final YukkuriEntity entity;
    private final PeerDefense defense;
    private final StrikeWindup bullyWindup = new StrikeWindup();
    private final GoTo.Travel approach = new GoTo.Travel();
    private final CareScan scan = new CareScan();
    private Bout bout;
    /** The bout's hold on this body's feet for a shove it takes part in; a body thrown off its balance is in nobody's hands. */
    private final MotorOwner feet = new MotorOwner() {
        @Override public String ownerId() { return DOMAIN; }
        @Override public boolean active() { return GroupInteractionGoal.this.active() && !(entity.motor().current() instanceof Stagger); }
    };
    private int cooldown, scanWait;
    private UUID declinedPeer;
    private long declinedUntil;
    private boolean defending, joined;
    public GroupInteractionGoal(YukkuriEntity entity) { this.entity=entity;defense=new PeerDefense(entity); }
    public PeerDefense defense() { return defense; }
    public void interrupt() { stop(); defense.stop(); }
    public boolean active() { return bout!=null&&!bout.ended; }
    /** These two bodies intend to meet, even between the closing steps when neither has a route. */
    public boolean meeting(YukkuriEntity peer) {
        return active() && peer.groupInteraction().bout == bout && entity != peer
                && (bout.kind != Kind.CONTEST || bout.contest != null && bout.contest.facingOff());
    }
    /** Verified contact already accumulated by the running bout; observation only. */
    public int contactProgress() { return active() ? bout.contactTicks : 0; }
    /** The other body of a contest that has reached real contact, or null; standing face to face is not yet a fight. */
    public UUID contestRival() {
        if (!active() || bout.kind != Kind.CONTEST || bout.contest == null || !bout.contest.fighting()) return null;
        return (entity == bout.first ? bout.second : bout.first).getUUID();
    }
    public String activity() {
        if (!active()) return Behaviors.IDLE;
        if (defending) return Behaviors.PROTECT_PEER;
        // After its last shove a match has nothing left to set itself for: neither looks proud before its own answer to the result.
        if (bout.tussle() != null && bout.tussle().over()) return Behaviors.IDLE;
        return switch (bout.kind) {
            case BULLY -> Behaviors.BULLY_PEER;
            case CONTEST -> bout.contest == null ? Behaviors.CONTEST_FACEOFF
                    : bout.contest.shoving() ? Behaviors.SUMO_PUSH
                    : bout.contest.sumo() ? Behaviors.SUMO_PREPARE : Behaviors.CONTEST_FACEOFF;
            case SUMO -> bout.contactTicks < 20 ? Behaviors.SUMO_PREPARE : Behaviors.SUMO_PUSH;
            case PROTECT -> Behaviors.IDLE;
        };
    }
    /** The clip the running contest declared for this body (a puff, a ram, a bow, a sulk); null in every other bout. */
    public YukkuriAction contestPose() {
        return active() && bout.kind == Kind.CONTEST && bout.contest != null ? entity.reactionAction() : null;
    }
    public boolean playfulSumo() { return active() && bout.kind == Kind.SUMO; }
    public int cooldown() { return cooldown; }
    public String detail() {
        return (!active()?"idle":"kind="+bout.kind
                +" contact="+bout.contactTicks+" elapsed="+bout.ticks) + " " + defense.detail();
    }
    public void clock() {
        defense.checkOpponent();
        if(cooldown>0)cooldown--;if(scanWait>0)scanWait--;
        scan.tick();
        if(active()&&!valid())breakInvalid();
        else if(bout!=null&&bout.ended)leave(bout);
    }
    public CompoundTag save() { var tag=new CompoundTag();tag.putInt("Cooldown",cooldown);return tag; }
    public void load(CompoundTag tag) { interrupt();cooldown=Math.clamp(tag.getInt("Cooldown"),0,24000); }
    private ServerLevel level() { return (ServerLevel)entity.level(); }
    /** Free of every other engagement; minor level-1 scratches and needs are checked per kind. */
    private static boolean free(YukkuriEntity e) { return free(e, Participation.Kind.CONTEST); }
    private static boolean free(YukkuriEntity e, Participation.Kind kind) {
        return !e.groupInteraction().defense().active()
                && Participation.can(e, kind, true)
                && e.life().mealTicks()==0
                && !e.dailyLife().active()&&!e.playLife().active()&&!e.family().active()&&!e.house().active()
                && !e.independence().active()&&!e.forageTrip().outing()&&!e.settlement().active()&&!e.settlement().duties().active()
                && !e.moldExile().active()&&!e.expedition().active()&&e.expedition().heardCall()==null
                && !e.agitation().active();
    }
    private static boolean available(YukkuriEntity e) {
        return free(e) && !ExamSession.running(e) && e.body().condition().readyForGroupPlay()
                && Participation.hasReserve(Participation.snapshot(e), e.groupInteraction().active());
    }
    /** A contest starts and runs with any needs, tired included (a sleepy or hungry body is who contests a bed), but not in fire or water. */
    private static boolean contestant(YukkuriEntity e, Contest.Prize prize) {
        return free(e)&&prize.admits(e);
    }
    private static boolean space(YukkuriEntity e) {
        if(e.isPassenger()||!e.onGround())return false;
        BlockPos pos=e.blockPosition();
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)if(!e.life().dryStand(pos.offset(x,0,z)))return false;
        return e.life().boutHazardFree(pos);
    }
    private static boolean challengeSpace(YukkuriEntity e) {
        return !e.isPassenger() && e.onGround() && e.life().gentleRoom(e.blockPosition());
    }
    private static boolean bullyOrQuarrel(YukkuriEntity a, YukkuriEntity b) {
        return a.social().remembersQuarrelWith(b) || b.social().remembersQuarrelWith(a)
                || a.danger().offenseOf(b.getUUID()).active() || b.danger().offenseOf(a.getUUID()).active();
    }
    private static double sumoWantOf(YukkuriEntity actor, YukkuriEntity peer, YukkuriWorldData relations) {
        var life = actor.life();
        var p = life.personality();
        return ContestOdds.sumoWant(actor.species().traits().sumo(),
                actor.dailyLife().boredom(), life.energy(), life.nutrition(),
                p.boldness(), p.selfControl(), actor.mind().unease(),
                life.hygiene(), actor.status().marks().dirt(),
                relations.affinity(actor.getUUID(), peer.getUUID()), p.fear(peer.getUUID()),
                life.isRestTime(), Sky.rainOn(actor), actor.level().isThundering(), life.temperature().cold());
    }
    private static boolean sumoEligible(YukkuriEntity e) {
        var family = e.family();
        boolean active = e.groupInteraction().active();
        boolean sound = active
                ? e.getHealth() > Math.max(3.0, e.getMaxHealth() * ContestOdds.FIGHT_HEALTH)
                : ContestOdds.fitToFight(e.getHealth(), e.getMaxHealth(), e.life().energy());
        boolean canPlayAge = family.stage() != FamilyLife.Stage.BABY && (family.adult() || e.childhood().canExercise());
        return sound && ContestOdds.playSumoEligible(canPlayAge, e.life().faltering(), family.hasUnsafeUnweanedYoung(),
                family.pregnant(), family.recovery() > 0, active)
                && Participation.can(e, Participation.Kind.PLAY, active)
                && (active || !family.listeningToBeckon() && DailyLife.wellAndFree(e, false, true));
    }
    public boolean challenge(YukkuriEntity peer) {
        if (!challengeable(peer)) return false;
        var relations = YukkuriWorldData.get(level());
        if (sumoWantOf(entity, peer, relations) <= 0) return false;
        int peerFear = peer.life().personality().fear(entity.getUUID());
        double peerWant = sumoWantOf(peer, entity, relations);
        if (ContestOdds.afraidToSumo(peerFear) || peerWant <= 0) {
            declinedPeer = peer.getUUID();
            declinedUntil = level().getGameTime() + 600;
            if (ContestOdds.afraidToSumo(peerFear) || peerFear > 0) declineSumoFromFear(peer, peerFear, peerWant);
            else GameplayLog.limited(entity, "social", "sumo_declined", 200, "sumo declined peer={} fear={} want={}", peer.getUUID(), peerFear, Math.round(peerWant));
            return false;
        }
        return reserve(peer, Kind.SUMO);
    }
    private void declineSumoFromFear(YukkuriEntity peer, int peerFear, double peerWant) {
        var asker = entity;
        peer.peerCues().offer(asker, self -> {
            if (!self.isAlive() || self.isPanicking() || self.groupInteraction().active()) return;
            Performances.play(self, "fear.puff_glance", Facts.of(""));
            Vec3 away = self.position().subtract(asker.position());
            Vec3 dir;
            if (away.horizontalDistanceSqr() > 1e-4) dir = new Vec3(away.x, 0, away.z).normalize();
            else {
                Vec3 look = new Vec3(-asker.getLookAngle().x, 0, -asker.getLookAngle().z);
                dir = look.horizontalDistanceSqr() > 1e-4 ? look.normalize() : new Vec3(1, 0, 0);
            }
            var dest = SurfaceApproach.beside(self, self.position().add(dir.scale(4)), 2,
                    at -> self.life().dryStand(BlockPos.containing(at)));
            if (dest != null) self.getNavigation().moveTo(dest.x, dest.y, dest.z, 0.9);
            GameplayLog.event(self, "social", "sumo declined peer={} fear={} want={} fled={}",
                    asker.getUUID(), peerFear, Math.round(peerWant), dest != null);
        });
    }
    private boolean challengeable(YukkuriEntity peer) {
        return entity.species().traits().sumo() > 0 && available(entity) && sumoEligible(entity) && challengeSpace(entity)
                && challengeablePeer(peer);
    }
    private boolean challengeablePeer(YukkuriEntity peer) {
        if(peer==entity||peer.level()!=entity.level()||cooldown>0||peer.groupInteraction().cooldown>0||active()||peer.groupInteraction().active()
                ||entity.distanceToSqr(peer)>16||Bonds.eitherMate(entity,peer)||huntsApart(peer)
                ||!ContestOdds.sumoPeersMatch(entity.family().adult(),peer.family().adult(),entity.getBbWidth(),peer.getBbWidth())
                ||!ContestOdds.sumoAllowedPair(bullyOrQuarrel(entity,peer),entity.life().personality().fear(peer.getUUID()))
                ||!available(peer)||!sumoEligible(peer)||!challengeSpace(peer)||!entity.hasLineOfSight(peer))return false;
        return true;
    }
    /**
     * Two bodies reach one prize (a bed at its lip, a food portion, a free play station). Both are stood down from their errand
     * (the life and play goals yield while a bout is on), and the bout plays the contest where they stand; a pair owned by one hand
     * does not tussle.
     */
    public boolean contest(YukkuriEntity rival, Contest.Prize prize) {
        if(rival==entity||Bonds.eitherMate(entity,rival)||huntsApart(rival)||rival.level()!=entity.level()||cooldown>0||rival.groupInteraction().cooldown>0||active()||rival.groupInteraction().active()
                ||!contestant(entity,prize)||!contestant(rival,prize))return false;
        // The bout must be runnable where the pair stands: an out-of-reach or out-of-sight rival would take both cooldowns and
        // then fail the running bout's own validity before either side puffed.
        if(entity.distanceToSqr(rival)>36||entity.isPassenger()||rival.isPassenger()
                ||!entity.hasLineOfSight(rival)||entity.body().dying()||rival.body().dying())return false;
        boolean mayPush=!prize.playOnly()&&Contest.mayPush(entity,rival);
        if(!reserve(rival,Kind.CONTEST))return false;
        bout.contest=Contest.begin(entity,rival,prize,mayPush);
        return true;
    }
    /** A predator and its prey settle nothing by puffing and shoving: neither stands up to nor gives way to the other. */
    private boolean huntsApart(YukkuriEntity peer) { return entity.profile().dangerToYukkuri()!=peer.profile().dangerToYukkuri(); }
    /** The one shove of every bout, contest blow and jealous push: it sends {@code pushed} off at {@code speed} blocks a step
     *  ({@link BodyAbility#shoveSpeed}). A cue the pushed body reads: it slides off in its own deciding pass (takePush). */
    public static void shove(YukkuriEntity pushed, YukkuriEntity pusher, double speed) { shove(pushed, pusher, speed, ""); }
    /** @param look the face it wears while it is tipped ("": the clip's own) */
    static void shove(YukkuriEntity pushed, YukkuriEntity pusher, double speed, String look) {
        pushed.groupInteraction().push=new Stagger(pusher.position(),speed,look);
    }
    /** Shoved, and not yet standing level again. */
    boolean unsteady() { return push!=null||entity.motor().tipped()>0; }
    /** The bout has become earnest: a contest, or a friendly sumo from its first shove on. */
    public boolean inEarnest() { return bout!=null&&(bout.contest!=null||bout.tussle!=null&&bout.tussle.rounds()>0); }
    private Stagger push;
    /** A shove has just hit this body and it has not moved by it yet. */
    boolean shoved() { return push!=null; }
    public void takePush() {
        var pushed=push;
        if(pushed==null)return;
        push=null;
        if(bout!=null&&bout.tussle()!=null)entity.beat("sumo_pushed_back","");
        entity.motor().run(feet,pushed);
    }
    private static boolean canReserve(YukkuriEntity self, YukkuriEntity peer, Kind kind) {
        if (self.groupInteraction().bout != null || peer.groupInteraction().bout != null) return false;
        return kind == Kind.SUMO || kind == Kind.CONTEST || space(self) && space(peer);
    }
    private boolean reserve(YukkuriEntity peer, Kind kind) { return reserve(peer, kind, false); }
    private boolean reserve(YukkuriEntity peer, Kind kind, boolean ownOpening) {
        if (!canReserve(entity, peer, kind)) return false;
        // The bout is one shared record; this body opens it, the peer is named in it and joins it on its own tick (join).
        bout=new Bout(entity,peer,kind);peer.groupInteraction().bout=bout;bout.created=level().getGameTime();
        bout.silent=kind==Kind.CONTEST||ownOpening;
        join();
        GameplayLog.event(entity, "social", "bout reserved kind={} peer={}", kind, peer.getUUID());
        return true;
    }
    /** This body's own side of entering the bout: it stands down its social, guards the relation, takes the cooldown and plays its opening. */
    private void join() {
        if(joined||bout==null)return;
        joined=true;
        var current=bout;var kind=current.kind;boolean opener=entity==current.first;
        var peer=opener?current.second:current.first;
        entity.social().stop();
        entity.life().personality().protectRelation(peer.getUUID());
        cooldown=2400;
        // A contest and a keepsake snatch own their opening beats; other bouts open with this shared reaction.
        if(current.silent)return;
        if (kind == Kind.SUMO) Performances.play(entity, "joy.sumo_start", Facts.of("sumo_start"));
        else if (opener) Performances.play(entity, "fear.bout_opened", Facts.of("mine"));
        else {
            entity.mind().felt(EmotionEvent.FRIGHTENED);
            Performances.play(entity, "fear.bout", Facts.of("bout_fear"));
        }
    }
    /** The bout ended while this body was in it: it lets go of its own part (the relation, the face-off hand-off), on its own tick. */
    private void leave(Bout ended) {
        if(bout!=ended)return;
        bullyWindup.cancel();
        if(joined)entity.life().personality().releaseRelation((entity==ended.first?ended.second:ended.first).getUUID());
        bout=null;defending=false;joined=false;
        entity.getNavigation().stop();
    }
    // ---- executor surface: offers are pure; the bout, its rolls and its opening beats are committed by beginOffer

    /** The drive domain of the bout executor. */
    public static final String DOMAIN = "bout";

    /** A running bout (held by either end), else one choice per peer this body could pick a fight or a sumo bout with. */
    public List<Desire> offers() {
        if(entity.level().isClientSide)return List.of();
        if(active()) {
            if(!valid())return List.of();
            var held=entity.drive().held();
            if(held!=null&&DOMAIN.equals(held.key().domain()))return List.of(held.desire());
            var peer=entity==bout.first?bout.second:bout.first;
            // The rival stands right here: a body drawn into a bout breaks off a stroll at once instead of walking on past it.
            return List.of(Desire.offer(DOMAIN,"bout",peer.getUUID(),90,0,Tier.ORDINARY,()->List.of(entity.blockPosition()),()->"bout "+bout.kind).aside(0));
        }
        if(scanWait>0||cooldown>0||!available(entity)||entity.inert())return List.of();
        boolean canSumo=entity.species().traits().sumo()>0&&challengeSpace(entity)&&sumoEligible(entity);
        boolean canBully=entity.life().personality().temperament().is(Gate.HARSH)&&entity.family().adult()&&space(entity);
        if(!canSumo&&!canBully)return List.of();
        var relations=YukkuriWorldData.get(level());
        double pairFocus=entity.family().singleWishFocus();
        long now=level().getGameTime();
        var out=new ArrayList<Desire>();
        for(var peer:scan.nearby(entity,4,40+Math.floorMod(entity.getId(),20),e->e!=entity&&!e.inert())) {
            var id=peer.getUUID();
            if(canSumo&&!(id.equals(declinedPeer)&&now<declinedUntil)&&challengeablePeer(peer)&&peer.status().marks().dirt()<2) {
                double want = PairingWish.dampDistraction(sumoWantOf(entity, peer, relations), pairFocus);
                if (want > 0)
                    out.add(Desire.offer(DOMAIN,"sumo",id,want,0,Tier.ORDINARY,
                            ()->List.of(entity.blockPosition(),peer.blockPosition()),()->"sumo"));
            }
            if(canBully&&bulliesPeer(peer,keepsakeOf(peer)))
                out.add(Desire.offer(DOMAIN,"bully",id,45,0,Tier.ORDINARY,()->List.of(entity.blockPosition(),peer.blockPosition()),()->"bully"));
        }
        return out;
    }

    public Commitment commitment() {
        if (!active()) return Commitment.NONE;
        return bout.kind == Kind.CONTEST && bout.contest != null && !bout.contest.bound() ? Commitment.SOFT : Commitment.HARD;
    }

    /** A keepsake the peer keeps is a reason of its own: the bout's strike takes the doll instead of hitting for it. */
    private boolean keepsakeOf(YukkuriEntity peer) { return entity.keepsake().keepsDoll(peer)&&entity.keepsake().canSnatch(); }

    /**
     * The surviving tick of a won offer. The staged end of a bout joins it; an opening takes its roll here, not while merely probed:
     * a miss spends the scan wait and starts nothing.
     */
    public boolean beginOffer(Desire offer) {
        if(active())return valid();
        if(!(level().getEntity((UUID)offer.target()) instanceof YukkuriEntity peer))return false;
        scanWait=160;
        if("sumo".equals(offer.intentId()))
            return entity.getRandom().nextFloat()<.25f*entity.species().traits().sumo()&&challenge(peer);
        return "bully".equals(offer.intentId())&&bully(peer);
    }

    /** Whether picking on {@code peer} is within this body's temper and the world's rules; pure, the roll and the rule come at the start. */
    private boolean bullies(YukkuriEntity peer, boolean keepsake) {
        return entity.life().personality().temperament().is(Gate.HARSH)&&entity.family().adult()&&space(entity)
                &&bulliesPeer(peer,keepsake);
    }
    private boolean bulliesPeer(YukkuriEntity peer, boolean keepsake) {
        // A provocative species (Marisa) picks fights sooner, and everybody picks on the easily bullied (Chen).
        return !Bonds.eitherMate(entity,peer)&&peer.groupInteraction().cooldown==0&&!peer.groupInteraction().active()
                &&entity.getBbWidth()>peer.getBbWidth()*1.3&&available(peer)
                &&!SettlementSociety.sparesHatlessBlame(entity,peer)&&!SettlementSociety.sparesHatlessBlame(peer,entity)
                &&(YukkuriWorldData.get(level()).affinity(entity.getUUID(),peer.getUUID())<=BondLevels.AFFINITY_HOSTILE||
                        !entity.treasure().full()&&peer.treasure().count()>0&&YukkuriWorldData.get(level()).affinity(entity.getUUID(),
                        peer.getUUID())<=BondLevels.AFFINITY_NEUTRAL||
                        keepsake&&YukkuriWorldData.get(level()).affinity(entity.getUUID(), peer.getUUID())<=BondLevels.AFFINITY_NEUTRAL)
                &&space(peer)&&entity.hasLineOfSight(peer);
        // A hatless stranger is despised and bullied through headwear.Contempt and the sanction, not here.
    }

    private boolean bully(YukkuriEntity peer) {
        boolean keepsake=keepsakeOf(peer);
        if(!bullies(peer,keepsake))return false;
        var personality=entity.life().personality();
        // A doll the peer keeps is a stronger motive than a mood: the snatch does not wait on the escalation roll.
        if (!keepsake && entity.getRandom().nextInt(100) >= personality.escalationScore()) return false;
        cooldown = 600;
        Choice choice = Choice.ALLOW;
        if (peer.pet().isPet() && peer.pet().ownedBy(entity.pet().owner())) {
            choice = entity.pet().conscience().tempted(HouseRule.NO_BULLYING, personality.escalationScore() / 100.0, 1);
            if (choice == Choice.HOLD) {
                PetScenes.act(entity, YukkuriAction.PUFF, "puff_open", "puff", 30, peer);
                PetScenes.later(entity, 30, () -> entity.pet().conscience().showHold(HouseRule.NO_BULLYING, personality.escalationScore() / 100.0, peer));
            }
            if (choice == Choice.HOLD || choice == Choice.WAIT) return false;
        }
        if (!reserve(peer,Kind.BULLY,keepsake)) return false;
        bout.rule = choice;
        if (keepsake) entity.keepsake().claim(peer);
        return true;
    }

    public ExecutorGate.Step advance() {
        tick();
        return active()?ExecutorGate.Step.RUNNING:ExecutorGate.Step.DONE;
    }
    private boolean live(YukkuriEntity e) {
        return e.level() == entity.level() && level().getEntity(e.getUUID()) == e
                && (bout.kind == Kind.CONTEST || bout.kind == Kind.PROTECT || bout.kind == Kind.BULLY && e != bout.first
                        ? stillContesting(e) : available(e));
    }
    /** A running contest, like standing up for a struck friend, outlasts wounds and needs: only a body no longer free to act, an event or its own defense ends it early. */
    private static boolean stillContesting(YukkuriEntity e) {
        return Participation.physicallyPresent(e)&&!WildEvents.reserved(e)&&!e.groupInteraction().defense().active();
    }
    private boolean valid() {
        if(active()&&level().getGameTime()-bout.created>=STALE)return false;
        if(!active()||bout.first.isPassenger()||bout.second.isPassenger()||!live(bout.first)||!live(bout.second)||bout.first.distanceToSqr(bout.second)>36)return false;
        if(bout.ticks >= (bout.contest != null ? bout.contest.endAt() : bout.kind == Kind.SUMO ? STALE : 240))return false;
        if ((bout.kind == Kind.SUMO || bout.kind == Kind.CONTEST || bout.kind == Kind.BULLY)
                && Bonds.eitherMate(bout.first, bout.second)) return false;
        if (bout.kind == Kind.SUMO && (!sumoEligible(bout.first) || !sumoEligible(bout.second))) return false;
        if (bout.kind == Kind.BULLY && (SettlementSociety.sparesHatlessBlame(bout.first, bout.second)
                || SettlementSociety.sparesHatlessBlame(bout.second, bout.first))) return false;
        if(bout.protectedPeer!=null&&(!bout.protectedPeer.isAlive()||bout.protectedPeer.isRemoved()||bout.protectedPeer.level()!=entity.level()
                ||level().getEntity(bout.protectedPeer.getUUID())!=bout.protectedPeer||bout.first.distanceToSqr(bout.protectedPeer)>64))return false;
        return bout.first.groupInteraction().bout==bout&&bout.second.groupInteraction().bout==bout;
    }
    /** Whether the running bout still holds (the executor's {@code stillValid}). */
    public boolean canContinueToUse() { return valid(); }
    private void tick() {
        if(!valid()){breakInvalid();return;}
        join();
        var current=bout;var peer=entity==current.first?current.second:current.first;
        entity.getLookControl().setLookAt(peer,30,30);
        if(current.kind==Kind.CONTEST) {
            faceContestant(current.contest, peer);
            if(current.contest.tussle()!=null)current.contest.tussle().act(entity,feet);
            if(entity==current.first){current.ticks++;if(current.contest.tick(current.ticks))stop();}
            return;
        }
        var tussle=current.tussle;
        double contact=tussle!=null?tussle.stance():(entity.getBbWidth()+peer.getBbWidth())*.5+.15;
        boolean windingBully = current.kind == Kind.BULLY && entity == current.first && bullyWindup.active();
        boolean touching = windingBully || entity.distanceToSqr(peer) <= contact * contact;
        if(tussle!=null){
            tussle.act(entity,feet);
            if(!tussle.closing(entity)){approach.stop();touching=true;}
        }
        // Before contact each body walks to the other by its own route; only the touch itself is the bout's.
        if (!touching) {
            var stand = SurfaceApproach.beside(entity, peer, contact - .05, .25, contact);
            if (stand == null) {
                stop();
                return;
            }
            var result = approach.tick("bout_approach", entity, stand, .8,
                    // Standing at the stand ends this walk too: a peer that slid on meanwhile is another stand, the next tick's.
                    () -> entity.distanceToSqr(peer) <= contact * contact || SurfaceApproach.arrived(entity, stand), peer);
            if (result == IntentRunner.Result.EXHAUSTED) {
                stop();
                return;
            }
        } else {
            approach.stop();
            SurfaceApproach.stopWalking(entity);
            SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), peer.position()));
        }
        if(entity!=current.first)return;
        current.ticks++;
        boolean canReach = entity.distanceToSqr(peer) <= contact * contact;
        if (current.kind == Kind.BULLY || current.kind == Kind.PROTECT) {
            boolean facing = StrikeCheck.inFront(peer.getX() - entity.getX(), peer.getZ() - entity.getZ(), entity.yBodyRot);
            if (windingBully) {
                var stage = bullyWindup.tick(entity, peer);
                if (stage == StrikeCheck.Windup.WINDING) return;
                if (stage == StrikeCheck.Windup.ABORTED
                        || !StrikeCheck.landsAtImpact(canReach, facing, Senses.sees(entity, peer))) {
                    current.contactTicks = 0;
                    return;
                }
            } else {
                if (!canReach || !Senses.sees(entity, peer) || (current.kind == Kind.BULLY && !facing)) return;
                int windupAt = Math.max(1, 20 - StrikeWindup.IMPACT_TICKS);
                if (current.contactTicks < (current.kind == Kind.BULLY ? windupAt : 20)) current.contactTicks++;
                if (current.kind == Kind.BULLY) {
                    if (current.contactTicks >= windupAt) {
                        var band = entity.life().personality().temperament().is(Gate.HARSH) ? "harsh" : "plain";
                        if (bullyWindup.prepare(entity, peer) && Performances.play(entity, "anger.bully_strike", Facts.of("").band(band)))
                            bullyWindup.commit(entity, peer, false);
                    }
                    return;
                }
                if (current.contactTicks < 20) return;
            }
        } else {
            if (!canReach && current.contactTicks < 20) return;
            current.contactTicks++;
            if (current.contactTicks < 20) return;
        }
        if(current.kind==Kind.BULLY) {
            entity.life().personality().decided("bully_peer");
            stop();
            // A keepsake the victim keeps is what this bout was fought over: the doll changes holders and nobody is hit.
            boolean snatched = entity.keepsake().beginSnatch(peer);
            boolean hit = false, stole = false;
            if (!snatched) {
                float healthBefore = peer.getHealth();
                hit = peer.hurt(level().damageSources().mobAttack(entity),1);
                if (hit) peer.life().personality().bulliedBy(entity.life().personality());
                GameplayLog.event(entity, "social", "bully strike peer={} accepted={} health={} -> {}", peer.getUUID(), hit, healthBefore, peer.getHealth());
                stole = entity.treasure().snatchFrom(peer);
                if (hit || stole) YukkuriSocial.quarrelled(entity, peer);
                if (hit || stole) TauntPee.trySpray(entity, peer);
                if(stole) {
                    entity.species().narrateTheft(true);
                    if (!hit) peer.respondToBullying(entity);
                }
            }
            if (current.rule.breached(snatched || hit || stole) && peer.pet().isPet() && peer.pet().ownedBy(entity.pet().owner()))
                entity.pet().conscience().breach(HouseRule.NO_BULLYING);
            if (snatched) return;
            if(!peer.life().hasAccessory()&&!Recognition.recognizes(entity,peer)&&peer.isAlive()){
                var bully = entity;
                peer.peerCues().offer(bully, self -> {
                    self.mind().addSlavePressure(6,"bullied_hatless");self.mind().feltSlavePressure(EmotionEvent.SOCIAL_HURT);
                    if (!self.isPanicking() && !self.groupInteraction().defense().active()
                            && Performances.play(self, "sad.bullied_hatless", Facts.of(""))) {
                        self.getLookControl().setLookAt(bully, 30, 30);
                        self.speak(ReactionSpeech.contempt(SettlementSociety.sameGroup(bully, self)));
                    }
                });
            }
            return;
        }
        if(current.kind==Kind.PROTECT) {
            stop();Provocation.puffAt(entity, peer);
            if (current.protectedPeer != null && current.protectedPeer.isBaby())
                Performances.play(entity, "anger.protect_taunt", Facts.of("protect_taunt_peer").to(peer));
            else Performances.play(entity, "anger.puff_stand", Facts.of("puff_protect").to(peer));
            GameplayLog.event(entity, "social", "protection puff directed attacker={} protected={}",
                    peer.getUUID(), current.protectedPeer == null ? null : current.protectedPeer.getUUID());
            return;
        }
        if(!tussle.tick())return;
        var winner=tussle.winner();var loser=tussle.loser();
        var lp = loser.life().personality();
        String endFace = ContestOdds.sumoLoserFace(lp.boldness(), lp.selfControl(), lp.friendliness());
        stop();
        // A bout that really hurt the loser ends in a quarrel; young play-sumo never deals damage or triggers a quarrel.
        boolean quarrelled = false;
        if(YukkuriConfig.SUMO_DAMAGE.get() && winner.family().adult() && loser.family().adult()) {
            var bout=loser.hurtInBoutResult(level().damageSources().mobAttack(winner),1);
            if(ShellLife.sumoTriggersQuarrel(bout.accepted(),bout.shell(),bout.loss())){YukkuriSocial.quarrelled(winner,loser);quarrelled=true;}
        }
        winner.beat("sumo_win", "sumo_win");
        winner.showWithDeferredLine(YukkuriAction.SUMO_WIN, YukkuriAction.SUMO_WIN.durationTicks(), winner.gladFace("smug"), "sumo_win", FaceRules.Tier.MEDIUM, 2,
                res -> GameplayLog.event(winner, "social", "sumo speech role=winner event=sumo_win spoken={}", res.spoken()));
        // Its line comes after the winner's: the longer hold leaves room for both. A hurt loser that quarrelled skips the friendly line.
        if (!quarrelled) {
            loser.beat("sumo_push_out", "sumo_lose");
            String loserStyle = FaceRules.Mood.lineStyle(endFace);
            loser.showWithDeferredLine(null, 0, endFace, "sumo_lose", FaceRules.Tier.LONG, 2, loserStyle,
                    res -> GameplayLog.event(loser, "social", "sumo speech role=loser event=sumo_lose spoken={}", res.spoken()));
        }
        var relations=YukkuriWorldData.get(level());relations.relate(entity.getUUID(),peer.getUUID(),1);relations.relate(peer.getUUID(),entity.getUUID(),1);
        entity.life().personality().experienced(Trait.FRIENDLINESS, 1, "sumo");
        peer.life().personality().experienced(Trait.FRIENDLINESS, 1, "sumo");
        GameplayLog.event(entity, "social", "sumo completed winner={} loser={} winnerHealth={} loserHealth={} contact={} loserFace={}",
                winner.getUUID(), loser.getUUID(), winner.getHealth(), loser.getHealth(), current.contactTicks, endFace);
    }
    /** A safe adult seeing two unrelated peers scuffle. A hunt, a gravely hurt victim and a fight involving
     * someone the witness cares for still carry their full weight. Callers already saw both parties. */
    public static boolean casualWitness(YukkuriEntity witness, YukkuriEntity victim, YukkuriEntity attacker) {
        return witness.family().adult() && !witness.body().weak() && !witness.fleeing() && !witness.fighting()
                && !attacker.profile().dangerToYukkuri() && !attacker.cannibalism().eatingFlesh()
                && !victim.profile().dangerToYukkuri() && !victim.cannibalism().eatingFlesh()
                && victim.isAlive() && !victim.body().dying() && !victim.body().weak() && victim.body().coreIntact()
                && Performances.relation(witness, victim).isEmpty() && Performances.relation(witness, attacker).isEmpty();
    }

    /** Let one short reaction cover the flurry, even when both the wound and the blow were visible. */
    public static void noticeScuffle(YukkuriEntity witness, YukkuriEntity attacker, EmotionEvent event) {
        boolean fresh = witness.mind().sinceWitnessShock() > FaceRules.Tier.SHORT.hi;
        witness.mind().witnessedScuffle(event, attacker.getUUID());
        if (!fresh) return;
        var traits = witness.life().personality().temperament();
        if (traits.is(Gate.BOLDISH)) Performances.playNoticed(witness, "fear.wound_witnessed", Facts.of(""));
        else Performances.playNoticed(witness, "fear.witnessed_attack", Facts.of(traits.is(Gate.TIMID) ? "witnessed_attack" : ""));
    }

    /** Only present, awake witnesses with actual sight react to an attack. No later knowledge is fabricated. */
    public static void witnessedAttack(YukkuriEntity victim,YukkuriEntity attacker) { witnessedAttack(victim, attacker, 1f); }
    public static void witnessedAttack(YukkuriEntity victim,YukkuriEntity attacker,float loss) {
        if(!(victim.level() instanceof ServerLevel level))return;
        var relations=YukkuriWorldData.get(level);
        for (var seen : Senses.witnesses(level, victim.getEyePosition(), null, Cue.BLOW, victim)) {
            var witness = seen.body();
            if (witness == attacker) continue;
            // A predator watching another predator tease or hunt prey does not cower as a victim; a tumbling victim keeps its own hurt beat.
            if (witness.profile().dangerToYukkuri() && attacker.profile().dangerToYukkuri()) continue;
            if (witness.component(YukkuriComponents.BODY_ROLL).tumbling()) continue;
            // Carrying, labouring, and hat-boat parents still witness and fear an attack; only stepping in requires DUTY.
            var s=Participation.snapshot(witness);
            if(!s.physicalBase(s.aboard(),false,false)||!Senses.perceivedHarm(witness,victim,attacker))continue;
            // A recognised parent or KinWitness responder already answered for this same hit.
            if(ProtectivePuff.parentOf(victim, witness)||witness.kinWitness().answers(victim, attacker))continue;
            if (casualWitness(witness, victim, attacker)) {
                noticeScuffle(witness, attacker, EmotionEvent.FRIGHTENED);
                continue;
            }
            // Kin and friends of the victim tremble; anyone else only starts (G3). Played at once: a witness that steps in to protect
            // shows its own surprise over it below.
            if (!witness.mind().feltWitnessed(EmotionEvent.FRIGHTENED, victim, attacker, loss, 100)) continue;
            Performances.play(witness, "fear.witnessed_attack", Facts.of("witnessed_attack").relation(Performances.relation(witness, victim)));
            // Kin and friends defend only someone they can actually recognise: without its accessory the victim is a stranger to them.
            boolean close=witness.life().canRecognize(victim)&&(Bonds.careKin(witness, victim)||relations.affinity(witness.getUUID(),victim.getUUID())>=BondLevels.AFFINITY_ATTACHED);
            var goal=witness.groupInteraction();
            if(!close||!witness.family().adult()||goal.cooldown>0||goal.active()||!free(witness,Participation.Kind.DUTY))continue;
            if(witness.getBbWidth()<attacker.getBbWidth()*.7||witness.getHealth()<witness.getMaxHealth()*.6)continue;
            if(!free(attacker,Participation.Kind.DUTY)||!space(witness)||!space(attacker))continue;
            goal.cooldown = 600;
            float roll = witness.getRandom().nextFloat();
            float chance = witness.life().personality().helpProbability(true, true);
            GameplayLog.event(witness, "social", "peer protection decision victim={} attacker={} chance={} roll={} accepted={}",
                    victim.getUUID(), attacker.getUUID(), chance, roll, roll < chance);
            if (roll >= chance) continue;
            attacker.groupInteraction().stop();
            if(!goal.reserve(attacker,Kind.PROTECT))continue;
            goal.defending=true;goal.bout.protectedPeer=victim;
            witness.life().personality().decided("protect_peer");
            Performances.play(witness, "fear.protect_peer", Facts.of("protect_peer"));relations.relate(witness.getUUID(),attacker.getUUID(),-5);break;
        }
    }
    private void faceContestant(Contest contest, YukkuriEntity peer) {
        double contact = contest.sumo() ? contest.tussle().stance() : Contest.reach(entity, peer);
        float bearing = SurfaceApproach.yaw(entity.position(), peer.position());
        if (contest.approaching(entity) && entity.distanceToSqr(peer) > contact * contact) {
            if (!contest.sumo()) {
                // Split the gap down the live line of centres. Both turn before stepping and neither aims past contact.
                SurfaceApproach.face(entity, bearing);
                if (!Contest.facing(entity, peer)) {
                    SurfaceApproach.stopWalking(entity);
                    return;
                }
                var delta = peer.position().subtract(entity.position());
                var midway = entity.position().add(delta.normalize().scale((delta.length() - (contact - .10)) / 2));
                var feet = SurfaceApproach.floor(entity, midway);
                if (feet != null && !SurfaceApproach.crossesBody(entity, entity.position(), feet, peer.getBoundingBox())
                        && SurfaceApproach.tryStraightStep(entity, feet, .8)) return;
            }
            // Keep the ordinary route for a blocked line (including a diagonal corner of the peer's box) and for sumo.
            var stand = SurfaceApproach.beside(entity, peer, contact - .10, .25, contact);
            if (stand != null && SurfaceApproach.walkResult(entity, stand, peer, .8) != SurfaceApproach.Result.BLOCKED) return;
        }
        // A puffer's one move (the spacing for both biggest puffs, or the faltering loser's half step back): it turns to face the
        // rival first, then steps straight to its stand still facing it; a refused step ends the move where it stands.
        var to = contest.moveTo(entity);
        if (to != null) {
            SurfaceApproach.face(entity, bearing);
            if (!Contest.facing(entity, peer)) {
                SurfaceApproach.stopWalking(entity);
                return;
            }
            if (SurfaceApproach.tryStraightStepKeepingFace(entity, to, .8)) return;
            contest.planted(entity);
        }
        // Cancel walking but leave real recoil intact, facing the body that pushed.
        SurfaceApproach.stopWalking(entity);
        SurfaceApproach.face(entity, bearing);
    }

    private void breakInvalid() {
        var current = bout;
        boolean frightenedBreak = current != null && !current.ended && current.kind == Kind.SUMO
                && (current.first.isPanicking() || Participation.distressed(current.first)
                        || current.second.isPanicking() || Participation.distressed(current.second));
        YukkuriEntity scared = frightenedBreak
                ? (current.first.isPanicking() || Participation.distressed(current.first) ? current.first : current.second)
                : null;
        YukkuriEntity other = scared == null ? null : (scared == current.first ? current.second : current.first);
        stop();
        if (!frightenedBreak) return;
        GameplayLog.event(current.first, "social", "bout broken off kind=SUMO reason=fright frightened=#{} peer=#{}",
                scared.getId(), other.getId());
        if (other.isAlive() && !other.isPanicking() && !Participation.distressed(other) && !other.hasReaction())
            other.showReaction("confused_small", "", FaceRules.Tier.SHORT);
    }

    public void stop() {
        approach.stop();
        var current=bout;
        if(current==null)return;
        // The one ending of the shared record; each body lets go of its own part (the peer on its own next tick).
        if(!current.ended){current.ended=true;
            if(current.contest!=null)current.contest.abandon();
            GameplayLog.event(current.first, "social", "bout ended kind={} peer={} elapsed={} contact={} protected={}",
                    current.kind, current.second.getUUID(), current.ticks, current.contactTicks,
                    current.protectedPeer == null ? null : current.protectedPeer.getUUID());
        }
        leave(current);
    }
}
