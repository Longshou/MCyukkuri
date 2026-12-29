package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.pet.PetPrivileges;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyLife.Task;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.geom.ContactStand;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.PetLife;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Choice;
import io.github.longshou.mcyukkuri.settlement.SettlementSeasons;
import io.github.longshou.mcyukkuri.settlement.SettlementSociety;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import java.util.Locale;

/** Mutual courtship reads one initiator clock; the owner keeps all durable family and goal state. */
final class Courtship {
    private final FamilyLife o;
    /** The father's own walk to the contact stand behind the mother, and the initiator's walk up to its partner. */
    private final GoTo.Travel rearWalk=new GoTo.Travel(), approachWalk=new GoTo.Travel();
    private int courtNearTicks, courtContactTicks, courtLoopTicks;
    private long courtStart=-1, courtContactStart=-1;
    private static final int COURT_ACCEPT_TICKS=28;
    /** A comeback can start 12 blocks away, then still needs time to turn and make contact. */
    static final int ROUND_TICKS=440;
    /** How long a candidate leaves the same adult alone after a refusal: 2–4 game days, shifted by character. */
    private static final int MAX_REFUSALS = 32;
    /** How far he walks back to a partner whose own work cut the last round short (the family search range). */
    private static final double COMEBACK_RANGE=12;
    /** How far round from facing him her body has to be before her back is an answer he can read (a whole turn). */
    private static final float REFUSAL_TURN=160;
    /** How near to facing him counts as her noticing him, the beat before she turns her back. */
    private static final float REFUSAL_NOTICE=30;
    /** How long a single adult keeps a just-seen suitable peer in mind across brief head-turns and social cooldown (30s, within STAY_NEAR_RANGE). */
    private static final long SUIT_MEMORY_TICKS = 600L;
    private UUID arranged, initiatingRuleOwner, receivingRuleOwner, affordedPeer, seenSuitId;
    private long seenSuitAt = Long.MIN_VALUE;
    /** Loaded ticks spent as a ready single adult without dependent young (grows tolerance of minor dirt over days). */
    private long singleTicks;
    /** Game time until which this body prioritizes washing/grooming after a dirt refusal or noticing a picky peer. */
    private long washWantedUntil = Long.MIN_VALUE;
    /** This round is the refusal he came to hear; this round is his walk back to a partner another goal took from him. */
    private boolean declinedRound, returning;
    /** One failed attempt's real geometry and, only for a MOVE interruption, its actual blocking Goal instance. Not saved. */
    private record FailedCourt(UUID peer, BlockPos from, BlockPos to, boolean heat, boolean ready, Goal receiverBlocker) {}
    private FailedCourt failed;
    private final Map<UUID, Long> refusedUntil = new HashMap<>();
    private boolean refusalRecorded;
    private int declineTicks;
    /** Her refusal answer has turned to look at him once; the turn away that follows is then really on screen. */
    private boolean refusalFaced;
    /** He has watched her turn to him in this round, so her back after it is a turn and not a pose she already held. */
    /** Whether the paired adult has begun answering this suitor's refused round, so her leaving ends it. */
    private boolean sawNotice, peerJoinedDecline;
    private boolean initiatorMother=true;

    Courtship(FamilyLife o) { this.o=o; }
    UUID arranged() { return arranged; }
    private void stopWalks() { rearWalk.stop();approachWalk.stop(); }
    void resetAttempt() {
        stopWalks();resetCourtProgress();declinedRound=false;returning=false;declineTicks=0;failed=null;
        refusalFaced=false;sawNotice=false;peerJoinedDecline=false;refusalRecorded=false;affordedPeer=null;
    }
    /** Called before FamilyLife drops its task/target. Cap and path failures never earn a comeback. */
    void reset() {
        var peer=o.target();
        // Stopped from outside between the initiator's result and its own tick: it still settles its own side of the contact.
        var result=pendingEnded();
        if(result!=null)settleContact(result,peer,result.peerRuleOwner());
        if(o.task()==Task.COURT&&peer!=null&&o.entity().isAlive()) {
            if(declinedRound) {
                if(!sawNotice)o.waitTicks(600);
            } else if(failed==null&&(courtLoopTicks==0||courtContactTicks<=requiredTicks()))
                failed=failure(peer,null);
        }
        stopWalks();resetCourtProgress();declinedRound=false;returning=false;declineTicks=0;refusalFaced=false;sawNotice=false;peerJoinedDecline=false;refusalRecorded=false;
        initiatingRuleOwner=receivingRuleOwner=affordedPeer=null;
    }

    private void pruneRefusals(long now) {
        refusedUntil.entrySet().removeIf(e -> e.getValue() <= now);
    }
    boolean refusedRecently(UUID peer) {
        if (peer == null || refusedUntil.isEmpty()) return false;
        Long until = refusedUntil.get(peer);
        return until != null && until > o.level().getGameTime();
    }
    private void recordRefusal(UUID peer) {
        if (peer == null || refusalRecorded) return;
        refusalRecorded = true;
        long now = o.level().getGameTime();
        pruneRefusals(now);
        long pause = PairingWish.refusalPauseTicks(o.entity().life().personality().temperament());
        refusedUntil.put(peer, now + pause);
        while (refusedUntil.size() > MAX_REFUSALS) {
            var oldest = refusedUntil.entrySet().stream().min(Map.Entry.comparingByValue()).orElse(null);
            if (oldest == null) break;
            refusedUntil.remove(oldest.getKey());
        }
        GameplayLog.event(o.entity(), "family", "court refusal pause partner={} pauseTicks={}", peer, pause);
    }
    boolean singleAdult() {
        return o.adult() && o.pairingEligible() && !standingPartner(o.entity());
    }
    boolean singlePermitted(YukkuriEntity other) {
        if (!singleAdult() || other == null || other == o.entity()) return false;
        return !o.entity().pet().conscience().binds(HouseRule.NO_SUKKIRI) || o.entity().pet().breedingPermitted(other.getUUID());
    }
    /** Read-only check whether this single adult strongly wants to greet/stay near/court {@code other} (liking checked separately for courtship). */
    private boolean singleInterestedBase(YukkuriEntity other) {
        var me = o.entity();
        if (me.profile().houseBody() || !singlePermitted(other) || !SettlementSeasons.mayCourtQuietly(me)) return false;
        if (refusedRecently(other.getUUID()) || standingPartner(other) || !o.compatibleWith(other) || !other.family().pairingEligible()) return false;
        if (!me.life().canRecognize(other) || !other.life().canRecognize(me)) return false;
        if (me.danger().isHostile(other.getUUID()) || SettlementSociety.avoids(me, other)) return false;
        if (me.life().hasUrgentNeed() || me.life().nutrition() < 65 || me.life().energy() < 50) return false;
        if (me.isPanicking() || me.grieving() || me.mind().nonYukkuri() || other.mind().nonYukkuri()) return false;
        if (me.life().personality().trust(other.getUUID()) < BondLevels.AFFINITY_NEUTRAL) return false;
        return true;
    }
    boolean singleApproachable(YukkuriEntity other) {
        return singlePermitted(other) && !standingPartner(other) && !refusedRecently(other.getUUID())
                && other.distanceToSqr(o.entity()) <= PairingWish.COURT_SIGHT * PairingWish.COURT_SIGHT
                && Senses.sees(o.entity(), other) && o.entity().life().reachable(other.blockPosition(), false);
    }
    void tickSingle() {
        if (singleAdult() && !o.hasDependentYoung()) singleTicks = Math.min(10L * 24_000L, singleTicks + 1);
        else singleTicks = 0;
    }
    long singleTicks() { return singleTicks; }
    boolean recentlyRefusedDirty() { return o.level().getGameTime() < washWantedUntil; }
    void markWashWanted() { washWantedUntil = o.level().getGameTime() + 1200L; }
    double dirtDistaste(YukkuriEntity self, YukkuriEntity peer) {
        var relations = YukkuriWorldData.get(o.level());
        return PairingWish.hygieneDistaste(new PairingWish.DirtInputs(
                self.life().hygiene(), self.status().marks().dirt(),
                peer.life().hygiene(), peer.status().marks().dirt(),
                self.profile().houseBody(), self.pet().isPet(),
                self.family().courtship().singleTicks, self.family().inBreedingPeriod(), self.family().pentUp(),
                self.life().personality().temperament(), relations.affinity(self.getUUID(), peer.getUUID())));
    }
    double washUrgency(boolean waterNear) {
        float hygiene = o.entity().life().hygiene();
        boolean recently = recentlyRefusedDirty();
        boolean wantsToPair = !recently && hygiene < PairingWish.WASH_FIRST_HYGIENE && singleWishFocus() > 0.0;
        return PairingWish.washFirstBoost(wantsToPair, hygiene, recently, waterNear);
    }
    double suitScore(YukkuriEntity other) {
        var me = o.entity();
        boolean boost = singlePermitted(other) && !standingPartner(other) && !refusedRecently(other.getUUID());
        int affinity = YukkuriWorldData.get(o.level()).affinity(me.getUUID(), other.getUUID());
        double base = PairingWish.courtDesire(boost, o.hasDependentYoung(), o.inBreedingPeriod(), o.pentUp(),
                me.life().personality().temperament(), affinity);
        boolean arr = other.getUUID().equals(arranged) || me.getUUID().equals(other.family().arrangedMate());
        if (arr) return base;
        double distaste = dirtDistaste(me, other);
        return distaste <= 0.0 ? base : Math.max(20.0, base - PairingWish.cleanPenalty(distaste));
    }
    double singleGreetBonus(YukkuriEntity other) {
        if (!singleInterestedBase(other) || other.distanceToSqr(o.entity()) > PairingWish.GREET_SIGHT * PairingWish.GREET_SIGHT) return 0.0;
        if (!Senses.sees(o.entity(), other)) return 0.0;
        return PairingWish.greetBonus(true, o.hasDependentYoung(), o.inBreedingPeriod(), o.pentUp(), o.entity().life().personality().temperament());
    }
    double singleStayScore(YukkuriEntity other) {
        if (!singleInterestedBase(other) || other.distanceToSqr(o.entity()) > PairingWish.STAY_NEAR_RANGE * PairingWish.STAY_NEAR_RANGE) return 0.0;
        long now = o.level().getGameTime();
        if (Senses.sees(o.entity(), other)) {
            seenSuitId = other.getUUID();
            seenSuitAt = now;
        } else if (!remembersSuit(other.getUUID(), now)) {
            return 0.0;
        }
        int affinity = YukkuriWorldData.get(o.level()).affinity(o.entity().getUUID(), other.getUUID());
        return PairingWish.stayNearScore(true, o.hasDependentYoung(), o.inBreedingPeriod(), o.pentUp(), o.entity().life().personality().temperament(), affinity);
    }
    private boolean baseSingleReady() {
        var me = o.entity();
        return !o.hasDependentYoung() && singleAdult() && !me.profile().houseBody() && SettlementSeasons.mayCourtQuietly(me)
                && !me.life().hasUrgentNeed() && me.life().nutrition() >= 65 && me.life().energy() >= 50
                && !me.isPanicking() && !me.grieving() && !me.mind().nonYukkuri();
    }
    private boolean remembersSuit(UUID id, long now) {
        return id.equals(seenSuitId) && now >= seenSuitAt && now - seenSuitAt <= SUIT_MEMORY_TICKS;
    }
    /** Read-only pairing focus in [0, 1] when a suitable single other is seen or just seen nearby (0 when paired, needy, endangered or tending young). */
    double singleWishFocus() {
        if (!baseSingleReady()) return 0.0;
        var me = o.entity();
        long now = o.level().getGameTime();
        var seen = o.level().getEntitiesOfClass(YukkuriEntity.class,
                me.getBoundingBox().inflate(PairingWish.STAY_NEAR_RANGE),
                peer -> peer.isAlive() && singleInterestedBase(peer) && Senses.sees(me, peer));
        if (!seen.isEmpty()) {
            seenSuitId = seen.getFirst().getUUID();
            seenSuitAt = now;
            return PairingWish.focus(true, false, o.inBreedingPeriod(), o.pentUp(), me.life().personality().temperament());
        }
        if (seenSuitId != null) {
            if (now >= seenSuitAt && now - seenSuitAt <= SUIT_MEMORY_TICKS
                    && o.level().getEntity(seenSuitId) instanceof YukkuriEntity peer && peer.isAlive()
                    && peer.distanceToSqr(me) <= PairingWish.STAY_NEAR_RANGE * PairingWish.STAY_NEAR_RANGE
                    && singleInterestedBase(peer)) {
                return PairingWish.focus(true, false, o.inBreedingPeriod(), o.pentUp(), me.life().personality().temperament());
            }
            seenSuitId = null;
        }
        return 0.0;
    }
    void save(CompoundTag tag) {
        if (singleTicks > 0) tag.putLong("SingleTicks", singleTicks);
        if (refusedUntil.isEmpty()) return;
        pruneRefusals(o.level().getGameTime());
        if (refusedUntil.isEmpty()) return;
        var list = new ListTag();
        refusedUntil.forEach((id, until) -> {
            var entry = new CompoundTag();
            entry.putUUID("Peer", id);
            entry.putLong("Until", until);
            list.add(entry);
        });
        tag.put("CourtRefusals", list);
    }
    void load(CompoundTag tag) {
        singleTicks = Math.max(0L, tag.getLong("SingleTicks"));
        refusedUntil.clear();
        if (!tag.contains("CourtRefusals", Tag.TAG_LIST)) return;
        long now = o.entity().level().isClientSide ? 0L : o.level().getGameTime();
        for (var item : tag.getList("CourtRefusals", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) item;
            if (!entry.hasUUID("Peer")) continue;
            long until = entry.getLong("Until");
            if (now == 0L || until > now) refusedUntil.put(entry.getUUID("Peer"), until);
        }
    }

    private FailedCourt failure(YukkuriEntity peer, Goal blocker) {
        boolean needHome = !singleAdult();
        return new FailedCourt(peer.getUUID(),o.entity().blockPosition(),peer.blockPosition(),
                o.inBreedingPeriod()&&peer.family().inBreedingPeriod(),ready(needHome)&&peer.family().ready(needHome),blocker);
    }

    /** A failed court at unchanged geometry is not reopened by the selector's ordinary wait expiring. */
    boolean mayStart(YukkuriEntity peer) {
        boolean needHome = !singleAdult();
        return failed==null||!failed.peer().equals(peer.getUUID())
                ||failed.receiverBlocker()==null&&(failed.heat()!=(o.inBreedingPeriod()&&peer.family().inBreedingPeriod())
                        ||failed.ready()!=(ready(needHome)&&peer.family().ready(needHome))
                        ||!failed.from().equals(o.entity().blockPosition())||!failed.to().equals(peer.blockPosition()));
    }

    /** Only a receiver which was participating and actually lost MOVE, or is held by exclusive control, interrupts the round. */
    boolean receiverInterrupted() {
        if(declinedRound||o.target()==null||!o.target().isAlive())return false;
        var peer=o.target();
        if(peer.family().courting(o.entity()))return false;
        var blocker=peer.moveOwner();
        if(courtNearTicks==0) {
            if(!peer.holdsExclusiveMove())return false;
        } else {
            if(blocker==null||peer.isIdleMoveOwner(blocker))return false;
        }
        if(courtNearTicks>0&&o.inBreedingPeriod()&&peer.family().inBreedingPeriod()) {
            failed=failure(peer,blocker);
            GameplayLog.event(o.entity(),"family","courtship interrupted partner={} receiverGoal={} nearTicks={}",peer.getUUID(),blocker,courtNearTicks);
        }
        courtStopped("receiver_move_taken");return true;
    }

    private FamilyLife leader() {
        if(o.target()==null)return null;
        FamilyLife leader=o.task()==Task.COURT?o:o.task()==Task.RECEIVE_COURT?o.target().family():null;
        if(leader==null||leader.task()!=Task.COURT||leader.target()==null||o.task()==Task.RECEIVE_COURT&&leader.target()!=o.entity()
                ||leader.target().family().task()!=Task.RECEIVE_COURT
                ||leader.target().family().target()!=leader.entity())return null;
        return leader;
    }

    /** Both partners read the initiator's uninterrupted server clock, never their travel time. */
    FamilyLife presentingCourt() {
        var leader=leader();
        if(o.entity().level().isClientSide||leader==null||leader.courtship().courtNearTicks==0||!safeContact(o.target()))return null;
        boolean needHome=!o.entity().pet().conscience().trystWith(o.target())&&!formingPair(o.target());
        boolean allowSelf=o.canAddStalkWhileCarrying()||o.target().family().canAddStalkWhileCarrying()&&o.brood()==null;
        boolean allowOther=o.target().family().canAddStalkWhileCarrying()||o.canAddStalkWhileCarrying()&&o.target().family().brood()==null;
        if(!leader.courtship().climax()&&(!ready(needHome,allowSelf,o.target())||!o.target().family().ready(needHome,allowOther,o.entity())))return null;
        return leader;
    }

    private boolean climax() { return courtLoopTicks>0&&courtContactTicks>courtLoopTicks; }
    private int requiredTicks() { return courtLoopTicks==0?0:courtLoopTicks+SukkiriTimeline.PEAK_END; }

    boolean finishingContact() {
        var leader=leader();
        return leader!=null&&leader.courtship().climax();
    }

    /** True while both sides have entered the same courtship meeting and it is still live. */
    boolean inMeeting() {
        return leader()!=null;
    }

    /** The two are in rear contact: a round under way ends by what the pair does, not by the heat window or a want running out. */
    private boolean touching() {
        var leader=leader();
        return leader!=null&&leader.courtship().courtContactTicks>0;
    }

    int roundTimeCap() {
        var leader=leader();
        return leader!=null&&leader.courtship().courtContactTicks>0 ? ROUND_TICKS+leader.courtship().requiredTicks() : ROUND_TICKS;
    }

    private boolean safeContact(YukkuriEntity peer) {
        var body=o.entity();
        return peer.level()==body.level()&&contactReady(body)&&contactReady(peer)
                &&body.distanceToSqr(peer)<=2.25&&body.hasLineOfSight(peer)&&peer.hasLineOfSight(body)
                &&o.supported()&&peer.family().supported();
    }

    private static boolean contactReady(YukkuriEntity body) {
        var s = Participation.snapshot(body);
        return s.physicalBase(s.aboard(), false, false) && !body.isVehicle()
                && FamilyData.mateWearRefusal(body, null) == null
                && !body.pet().busy() && body.body().coreIntact()
                && !body.grieving() && !body.predator().active();
    }

    String courtActivity() {
        var leader=presentingCourt();
        return leader==null?Behaviors.COURTSHIP:leader.courtship().courtNearTicks<=COURT_ACCEPT_TICKS?Behaviors.PAIRING_ACCEPT:Behaviors.PAIRING;
    }

    long courtAnimationStart() {
        var leader=presentingCourt();
        if(leader==null)return -1;
        var court=leader.courtship();
        if(court.courtContactTicks>0)return court.courtContactStart+(court.climax()?court.courtLoopTicks:0);
        return court.courtStart+(court.courtNearTicks<=COURT_ACCEPT_TICKS?0:COURT_ACCEPT_TICKS);
    }

    YukkuriAction contactAction() {
        var leader=presentingCourt();
        if(leader==null)return null;
        var court=leader.courtship();
        if(court.courtContactTicks==0)return null;
        boolean mother=o.entity()==court.mother(leader.entity(),leader.target());
        if(mother)return court.climax()?YukkuriAction.SUKKIRI_MAMU_CLIMAX:YukkuriAction.SUKKIRI_MAMU_LOOP;
        return court.climax()?YukkuriAction.SUKKIRI_PAIR_CLIMAX:YukkuriAction.SUKKIRI_PAIR_LOOP;
    }

    /** Display-only projection of the real court stage. No second client-side court state exists. */
    CompoundTag state() {
        var tag=new CompoundTag();
        var leader=presentingCourt();if(leader==null)return tag;
        var court=leader.courtship();
        tag.putString("Phase",court.courtContactTicks>0?"CONTACT":court.courtNearTicks<=COURT_ACCEPT_TICKS?"ACCEPT":"ALIGN");
        tag.putLong("Start",courtAnimationStart());
        tag.putInt("Required",court.requiredTicks());
        tag.putString("Role",o.entity()==court.mother(leader.entity(),leader.target())?"MAMU":"PENI");
        tag.putInt("TargetId",o.target().getId());
        return tag;
    }

    String describe() {
        return "phase="+(courtStart<0?"idle":courtContactTicks>0?"contact":courtNearTicks<=COURT_ACCEPT_TICKS?"accept":"align")
                +" nearTicks="+courtNearTicks+" contactTicks="+courtContactTicks+" requiredTicks="+requiredTicks()
                +" mother="+(courtStart<0?"pending":initiatorMother?"initiator":"receiver")
                +" returning="+returning+" failedPeer="+(failed==null?null:failed.peer())+" receiverGoal="+(failed==null?null:failed.receiverBlocker());
    }

    void resetCourtProgress(){courtNearTicks=courtContactTicks=courtLoopTicks=0;courtStart=courtContactStart=-1;}

    private int loopTicks(YukkuriEntity peer) {
        var body=o.entity();
        var relations=YukkuriWorldData.get(o.level());
        double affinity=(relations.affinity(body.getUUID(),peer.getUUID())+relations.affinity(peer.getUUID(),body.getUUID()))/2.0;
        double bond=Math.clamp((affinity-BondLevels.AFFINITY_COOPERATIVE)/(100-BondLevels.AFFINITY_COOPERATIVE),0,1);
        double control=(body.life().personality().selfControl()+peer.life().personality().selfControl())/200.0;
        double pace=.6*control+.4*bond;
        if(o.inBreedingPeriod()||peer.family().inBreedingPeriod())pace*=.5;
        int cycle=SukkiriTimeline.PAIR_CYCLE;
        return Math.min(SukkiriTimeline.cycles((int)Math.ceil(100+500*pace),cycle),600/cycle*cycle);
    }

    void facePartner(){
        float yaw=(float)(Mth.atan2(o.target().getZ()-o.entity().getZ(),o.target().getX()-o.entity().getX())*Mth.RAD_TO_DEG)-90;
        o.face(Mth.approachDegrees(o.entity().getYRot(),yaw,8));
    }

    boolean introduce(YukkuriEntity other) {
        if(other==o.entity()||!o.adult()||!other.family().adult()||o.entity().profile().houseBody()!=other.profile().houseBody()
                ||o.entity().profile().aquatic()!=other.profile().aquatic()
                ||o.entity().profile().dangerToYukkuri()!=other.profile().dangerToYukkuri()
                ||o.entity().level()!=other.level()||o.entity().distanceToSqr(other)>64)return false;
        var data=FamilyData.get(o.level());data.register(o.entity());data.register(other);
        if(Bonds.biological(o.entity(), other)||data.busyParent(o.entity().getUUID())||data.busyParent(other.getUUID()))return false;
        if(!data.pair(o.entity(),other,false))return false;
        other.family().waitTicks(0);o.waitTicks(0);
        o.entity().setPersistenceRequired();other.setPersistenceRequired();Performances.play(o.entity(), "joy.match_intro", Facts.of("pair_formed").to(other));Performances.play(other, "joy.match_intro", Facts.of("pair_formed").to(o.entity()));
        return true;
    }

    /** Expected awake metabolic nutrition cost for one courtship round against {@code peer}. */
    private float actBurn(YukkuriEntity peer) {
        if (peer == null) return 0f;
        int ticks = COURT_ACCEPT_TICKS + loopTicks(peer) + SukkiriTimeline.PEAK_END;
        float interval = Math.max(20, YukkuriConfig.HUNGER_INTERVAL.get() * o.entity().profile().hungerIntervalMultiplier());
        return 2f * o.entity().life().nutritionDemand() * ticks / interval;
    }
    private boolean canAffordCarry(YukkuriEntity peer) {
        return StalkRules.canAffordAnotherStalk(o.entity().life().nutrition(), o.owedStemNutrition(), actBurn(peer));
    }
    /** True when this carrier already passed affordability when her live courtship round with {@code peer} began. */
    boolean affordedWith(YukkuriEntity peer) {
        return peer != null && (o.task() == Task.COURT || o.task() == Task.RECEIVE_COURT)
                && o.target() == peer && peer.getUUID().equals(affordedPeer);
    }

    boolean ready() { return ready(true, false, null); }

    boolean ready(boolean needHome) { return ready(needHome, false, null); }

    boolean ready(boolean needHome, boolean allowStalkRecovery) { return ready(needHome, allowStalkRecovery, null); }

    boolean ready(boolean needHome, boolean allowStalkRecovery, YukkuriEntity peer) {
        return ready(needHome, allowStalkRecovery, peer, false);
    }

    /** {@code peer}: the one courted (a carrier's stalk is paid for once per round); {@code allowBellyCutHouseFather}: a cut house body still fathers eggs. */
    boolean ready(boolean needHome, boolean allowStalkRecovery, YukkuriEntity peer, boolean allowBellyCutHouseFather) {
        var s = Participation.snapshot(o.entity());
        boolean fertile = !o.sterile() || allowBellyCutHouseFather && o.entity().profile().houseBody() && !o.entity().subspecies().deficient();
        return o.entity().status().identity().canConceive()&&o.adult()&&fertile&&!o.elder()&&(o.recovery()==0||allowStalkRecovery)
                &&FamilyData.mateWearRefusal(o.entity(),null)==null
                &&s.physicalBase(s.aboard(), false, false)&&o.entity().body().coreIntact()
                &&!o.entity().predator().active()&&!o.entity().agitation().blocksCourtship()
                &&!o.entity().pet().busy()&&!o.entity().grieving()
                &&!o.entity().isVehicle()&&!o.carry().carrying()&&!o.laboring()&&!o.birthDuty()&&!o.entity().isLeashed()
                &&!o.entity().life().hasUrgentNeed()
                &&(allowStalkRecovery&&o.canAddStalkWhileCarrying()
                        ?StalkRules.carrierCanProceed(affordedWith(peer),o.entity().life().nutrition(),o.owedStemNutrition(),actBurn(peer))
                        :o.entity().life().nutrition()>=65)
                &&o.entity().life().energy()>=50
                &&o.entity().getHealth()>=o.entity().getMaxHealth()*.8&&o.entity().body().condition().readyForReproduction()
                &&!o.entity().conditions().blocksConception()&&o.entity().life().mealTicks()==0&&(!needHome
                        ||o.nestStand()!=null);
    }

    void arrange(UUID other){arranged=other;}

    /** Shop service check: can the two mate if brought together, ignoring distance, homes, recognition and affinity. */
    static boolean arrangedMatch(YukkuriEntity a,YukkuriEntity b) {
        a.family().arrange(b.getUUID());b.family().arrange(a.getUUID());
        try { return a.family().canReproduceWith(b)&&b.family().canReproduceWith(a); }
        finally { a.family().arrange(null);b.family().arrange(null); }
    }

    /** Long-lived compatibility for breeding permits: species rules and fertility, not momentary condition. */
    boolean compatibleWith(YukkuriEntity other) {
        if(other==o.entity()||o.entity().level()!=other.level()||!o.adult()||!other.family().adult()||o.sterile()||other.family().sterile()||o.elder()||other.family().elder()
                ||o.entity().profile().houseBody()!=other.profile().houseBody()||o.entity().profile().dangerToYukkuri()!=other.profile().dangerToYukkuri()
                        ||o.entity().profile().aquatic()!=other.profile().aquatic())return false;
        return !Bonds.biological(o.entity(), other);
    }

    private static Choice courtChoice(YukkuriEntity body, YukkuriEntity peer) {
        return body.pet().conscience().tempted(HouseRule.NO_SUKKIRI, body.family().pentUp() / 100, 1,
                body.pet().breedingPermitted(peer.getUUID()));
    }

    private static boolean resists(YukkuriEntity body, YukkuriEntity peer, Choice choice) {
        if (choice != Choice.HOLD && choice != Choice.WAIT) return false;
        body.family().heldCourtship(peer, choice);
        return true;
    }

    private boolean dirtRefuses(YukkuriEntity refuser, YukkuriEntity suitor) {
        double distaste = dirtDistaste(refuser, suitor);
        if (!PairingWish.refusesDirty(distaste)) return false;
        refuser.showReaction("distaste", "", FaceRules.Tier.MEDIUM, suitor);
        refuser.getLookControl().setLookAt(suitor, 20, 20);
        if (suitor.life().hygiene() < PairingWish.WASH_FIRST_HYGIENE) suitor.family().courtship().markWashWanted();
        if (refuser.life().hygiene() < PairingWish.WASH_FIRST_HYGIENE) refuser.family().courtship().markWashWanted();
        GameplayLog.event(refuser, "family",
                "court refused reason=dirty peer={} distaste={} ownHygiene={} peerHygiene={} peerDirt={} singleDays={}",
                suitor.getUUID(), String.format(Locale.ROOT, "%.2f", distaste),
                Math.round(refuser.life().hygiene()), Math.round(suitor.life().hygiene()),
                suitor.status().marks().dirt(), String.format(Locale.ROOT, "%.2f", refuser.family().courtship().singleTicks / 24_000.0));
        return true;
    }

    boolean allowCourt(YukkuriEntity other) {
        var body = o.entity();
        boolean arr = other.getUUID().equals(arranged) || body.getUUID().equals(other.family().arrangedMate());
        var mine = courtChoice(body, other);
        if (resists(body, other, mine)) { o.waitTicks(600); return false; }
        var theirs = courtChoice(other, body);
        if (resists(other, body, theirs)) { o.waitTicks(600); return false; }
        if (!arr && (dirtRefuses(body, other) || dirtRefuses(other, body))) { o.waitTicks(600); return false; }
        initiatingRuleOwner = mine == Choice.BREAK ? body.pet().owner() : null;
        receivingRuleOwner = theirs == Choice.BREAK ? other.pet().owner() : null;
        return true;
    }

    boolean canReproduceWith(YukkuriEntity other) {
        return pairingAllowed(other)&&withinCourtReach(other);
    }

    /**
     * Everything the pairing itself requires of the two, before the walk: readiness, recognition and the ledger's pairing.
     * Single adults meeting may pair regardless of nest distance or homelessness (giving birth stays nest-gated in FamilyData.plan).
     * Shared by offer, commit, stillWanted and comeback so there is only one predicate.
     */
    boolean pairingAllowed(YukkuriEntity other) {
        return pairingAllowed(other,false);
    }
    private boolean alreadyPartners(YukkuriEntity other) {
        return other!=null&&other.getUUID().equals(o.entity().family().partner())
                &&o.entity().getUUID().equals(other.family().partner());
    }
    private boolean formingPair(YukkuriEntity other) {
        return !alreadyPartners(other)&&!hasOtherStandingPartner(o.entity(),other)&&!hasOtherStandingPartner(other,o.entity());
    }
    private boolean nestsAllowConception(YukkuriEntity other) {
        boolean arr=other.getUUID().equals(arranged)||o.entity().getUUID().equals(other.family().arrangedMate());
        boolean tryst=o.entity().pet().conscience().trystWith(other);
        var a=o.nestStand();var b=other.family().nestStand();
        boolean both=a!=null&&b!=null;
        return PairingWish.mayConceive(arr,tryst,both,both?a.distSqr(b):Double.POSITIVE_INFINITY);
    }
    private boolean pairingAllowed(YukkuriEntity other,boolean declined) {
        boolean arr=other.getUUID().equals(arranged)||o.entity().getUUID().equals(other.family().arrangedMate());
        boolean tryst=o.entity().pet().conscience().trystWith(other);
        boolean forming=formingPair(other);
        boolean needHome=!arr&&!tryst&&!forming;
        boolean arrangedOrMate=arr||other.getUUID().equals(o.partner());
        boolean selfStalk=o.canAddStalkWhileCarrying(),otherStalk=other.family().canAddStalkWhileCarrying();
        if(!arr&&(selfStalk&&!o.wishfulForAnotherStalk()||otherStalk&&!other.family().wishfulForAnotherStalk()))return false;
        boolean allowSelf=selfStalk||arrangedOrMate&&otherStalk&&o.brood()==null;
        boolean allowOther=otherStalk||arrangedOrMate&&selfStalk&&other.family().brood()==null;
        boolean allowHouseBellyCutFather=o.entity().profile().houseBody()&&!o.sterile();
        if(other==o.entity()||!arr&&(o.entity().dailyLife().inPairContact()||other.dailyLife().inPairContact())||o.entity().level()!=other.level()||!ready(needHome,allowSelf,other)||!other.family().ready(needHome,allowOther,o.entity(),allowHouseBellyCutFather)
                ||o.entity().profile().houseBody()!=other.profile().houseBody()||o.entity().profile().dangerToYukkuri()!=other.profile().dangerToYukkuri()||!arr
                        &&(!o.entity().life().canRecognize(other)||!other.life().canRecognize(o.entity())))return false;
        if(!FamilyData.get(o.level()).canPair(o.entity(),other,true,declined))return false;
        // The aquatic kind only pairs within itself: aquatic couples are two aquatic Marisa.
        if(o.entity().profile().aquatic()!=other.profile().aquatic())return false;
        var relations=YukkuriWorldData.get(o.level());
        if(Bonds.biological(o.entity(),
                other)||!arr&&(relations.affinity(o.entity().getUUID(),other.getUUID())<BondLevels.AFFINITY_COOPERATIVE||relations.affinity(other.getUUID(),
                        o.entity().getUUID())<BondLevels.AFFINITY_COOPERATIVE))return false;
        if(arr||tryst)return true;
        if(!declined&&refusedRecently(other.getUUID()))return false;
        if(forming)return true;
        return nestsAllowConception(other);
    }

    /** In touch: close enough to court with a real route between them (an arranged pairing never needed the walk). */
    boolean withinCourtReach(YukkuriEntity other) {
        boolean arr=other.getUUID().equals(arranged)||o.entity().getUUID().equals(other.family().arrangedMate());
        return other!=o.entity()&&o.entity().level()==other.level()
                &&(arr||o.entity().distanceToSqr(other)<=9&&o.entity().life().reachable(other.blockPosition(),false));
    }

    private YukkuriEntity mother(YukkuriEntity first,YukkuriEntity second) {
        return initiatorMother?first:second;
    }

    private Vec3 rearStand(YukkuriEntity receiver,YukkuriEntity giver) {
        var forward=Vec3.directionFromRotation(0,receiver.getYRot());
        double spacing=ContactStand.courtRear(receiver.getBbWidth(),giver.getBbWidth());
        var at=receiver.position().subtract(forward.scale(spacing));
        var ground=SurfaceApproach.floor(giver,at);
        return ground==null?at:ground;
    }

    private boolean rearAligned(YukkuriEntity mother,YukkuriEntity father) {
        return father.distanceToSqr(rearStand(mother,father))<=.36&&father.distanceToSqr(mother)<=2.25;
    }

    /** The nominal stand when reachable, else the closest reachable floor point within {@code maxPeerDistSqr} of {@code receiver} and {@code .36} sqr of {@code nominal}. */
    private Vec3 reachableStand(YukkuriEntity receiver,YukkuriEntity giver,Vec3 nominal,double maxNominalDistSqr,double maxPeerDistSqr) {
        if(giver.distanceToSqr(nominal)<=GoTo.CONTACT_ARRIVED*GoTo.CONTACT_ARRIVED||SurfaceApproach.canApproach(giver,nominal))return nominal;
        Vec3 best=null;double bestDist=Double.MAX_VALUE;
        for(double r:new double[]{.35,.5,.85})for(int i=0;i<8;i++){
            double a=i*Math.PI/4;
            var candidate=SurfaceApproach.floor(giver,nominal.add(Math.cos(a)*r,0,Math.sin(a)*r));
            if(candidate==null||candidate.distanceToSqr(nominal)>maxNominalDistSqr||candidate.distanceToSqr(receiver.position())>maxPeerDistSqr)continue;
            if(!SurfaceApproach.canApproach(giver,candidate))continue;
            double d=candidate.distanceToSqr(nominal);
            if(d<bestDist){bestDist=d;best=candidate;}
        }
        return best==null?nominal:best;
    }

    /** The nominal rear stand when reachable, else the closest reachable floor point still within {@link #rearAligned} range. */
    private Vec3 reachableRear(YukkuriEntity receiver,YukkuriEntity giver) {
        return reachableStand(receiver,giver,rearStand(receiver,giver),.36,2.25);
    }

    /** The receiver turns away and the father really walks behind her; neither side is teleported into contact. */
    private void tickRearApproach(FamilyLife self,FamilyLife leader) {
        var court=leader.courtship();var mother=mother(leader.entity(),leader.target());var father=mother==leader.entity()?leader.target():leader.entity();
        if(self.entity()==mother) {
            self.entity().getNavigation().stop();
            float yaw=(float)(Mth.atan2(mother.getZ()-father.getZ(),mother.getX()-father.getX())*Mth.RAD_TO_DEG)-90;
            self.face(Mth.approachDegrees(mother.getYRot(),yaw,8));
        } else {
            float yaw=(float)(Mth.atan2(mother.getZ()-father.getZ(),mother.getX()-father.getX())*Mth.RAD_TO_DEG)-90;
            self.face(Mth.approachDegrees(father.getYRot(),yaw,8));
            var walk=self.courtship().rearWalk;
            // Wait until she has finished turning her back toward him instead of chasing a swinging rear stand around the room.
            if(court.courtContactTicks==0&&Math.abs(Mth.wrapDegrees(yaw-mother.getYRot()))>25) {
                walk.stop();father.getNavigation().stop();return;
            }
            var rear=reachableRear(mother,father);
            if(court.courtContactTicks==0) {
                var result=walk.tickAgainst("court_rear",father,rear,.8,()->rearAligned(mother,father),mother);
                if(result==IntentRunner.Result.EXHAUSTED) {
                    court.courtStopped("rear_path_failed");
                    self.stop();
                }
            } else { walk.stop();father.getNavigation().stop(); }
        }
    }

    private void faceRearContact(FamilyLife self,FamilyLife leader) {
        var mother=mother(leader.entity(),leader.target());var father=mother==leader.entity()?leader.target():leader.entity();
        self.entity().getNavigation().stop();
        float yaw=(float)(Mth.atan2(mother.getZ()-father.getZ(),mother.getX()-father.getX())*Mth.RAD_TO_DEG)-90;
        self.face(Mth.approachDegrees(self.entity().getYRot(),yaw,8));
    }

    void tickCourt() {
        if(!stillWanted()){
            courtStopped("pair_requirements_changed");o.stop();return;
        }
        o.entity().getLookControl().setLookAt(o.target(),20,20);
        if(declinedRound){tickDeclined();return;}
        // The other goal must actually accept this individual, not merely happen to stand nearby.
        if(o.target().family().task()!=Task.RECEIVE_COURT||o.target().family().target()!=o.entity()) {
            resetCourtProgress();
            if(o.target().family().task()!=Task.NONE){courtStopped("partner_busy");o.stop();return;}
            if(o.entity().distanceToSqr(o.target())>2.25||!o.entity().hasLineOfSight(o.target()))approachPeer();
            else o.entity().getNavigation().stop();
            return;
        }
        if(o.entity().distanceToSqr(o.target())>2.25||!o.entity().hasLineOfSight(o.target())||!o.target().hasLineOfSight(o.entity())
                ||!o.supported()||!o.target().family().supported()) {
            resetCourtProgress();
            approachPeer();
            return;
        }
        if (!safeContact(o.target())) {
            courtStopped("pair_requirements_changed");
            o.stop();
            return;
        }
        if(courtNearTicks==0){
            courtStart=o.level().getGameTime();courtLoopTicks=loopTicks(o.target());
            GameplayLog.limited(o.entity(),"family","court.accept",200,
                    "courtship acceptance started partner={} requiredTicks={}", () -> new Object[]{o.target().getUUID(),requiredTicks()});
        }
        courtNearTicks++;
        if(courtNearTicks<=COURT_ACCEPT_TICKS){o.entity().getNavigation().stop();facePartner();return;}
        if(courtContactTicks==0) {
            tickRearApproach(o,o);
            if(o.task()==Task.COURT&&rearAligned(mother(o.entity(),o.target()),mother(o.entity(),o.target())==o.entity()?o.target():o.entity())) {
                courtContactTicks=1;courtContactStart=o.level().getGameTime();
                GameplayLog.event(o.entity(),"family","courtship contact started partner={} loopTicks={} requiredTicks={} mother={} father={}",
                        o.target().getUUID(),courtLoopTicks,requiredTicks(),mother(o.entity(),o.target()).getUUID(),
                        (mother(o.entity(),o.target())==o.entity()?o.target():o.entity()).getUUID());
            }
            return;
        }
        if(!climax()&&!rearAligned(mother(o.entity(),o.target()),mother(o.entity(),o.target())==o.entity()?o.target():o.entity())) {
            GameplayLog.limited(o.entity(),"family","court.contact_lost",200,"courtship rear contact lost partner={} contactTicks={}",o.target().getUUID(),courtContactTicks);
            courtContactTicks=0;courtContactStart=-1;tickRearApproach(o,o);return;
        }
        faceRearContact(o,o);
        int contactTick=++courtContactTicks-1;
        YukkuriEntity peer=o.target(),mother=mother(o.entity(),peer),father=mother==o.entity()?peer:o.entity();
        int climaxTick=contactTick-courtLoopTicks;
        var beat=SukkiriTimeline.beatAt(climaxTick);
        if(beat!=null) {
            boolean fatherSpoke=father.speakSynchronizedCue(beat.line),motherSpoke=mother.speakSynchronizedCue(beat.line);
            GameplayLog.event(o.entity(),"family","courtship beat={} line={} partner={} tick={} climaxTick={} fatherSpoke={} motherSpoke={}",
                    beat.marker,beat.line,peer.getUUID(),contactTick,climaxTick,fatherSpoke,motherSpoke);
            if(beat==SukkiriTimeline.Beat.RELEASE) {
                ReproductionEffects.release(o.level(),father,mother);
                GameplayLog.event(o.entity(),"family","courtship release partner={} tick={} requiredTicks={} droplets=8 hearts=2",
                        peer.getUUID(),contactTick,requiredTicks());
            }
        }else if(climaxTick==SukkiriTimeline.Beat.RELEASE.tick+8){
            ReproductionEffects.droplets(o.level(),mother,4);
            GameplayLog.event(o.entity(),"family","courtship release tail partner={} tick={} requiredTicks={} droplets=4",
                    peer.getUUID(),contactTick,requiredTicks());
        }
        if(climaxTick==SukkiriTimeline.PEAK_END) {
            boolean motherHeat=mother.family().inBreedingPeriod(),fatherHeat=father.family().inBreedingPeriod();
            boolean wasPaired=alreadyPartners(peer);
            boolean hasOther=hasOtherStandingPartner(o.entity(),peer)||hasOtherStandingPartner(peer,o.entity());
            var kind=mother.family().naturalBirthKind(father);
            var brood=nestsAllowConception(peer)&&kind!=null
                    ? FamilyData.get(o.level()).conceive(mother,father,kind,GlobalPos.of(o.level().dimension(),mother.family().birthAnchor()))
                    : null;
            boolean newlyPaired=false;
            if(brood!=null)PetPrivileges.voluntaryBrood(brood.id, mother, father);
            else if(PairingWish.shouldPair(false,wasPaired,hasOther)) {
                newlyPaired=FamilyData.get(o.level()).pair(mother,father,true);
                if(newlyPaired) {
                    o.entity().habitat().seekHomeNow();
                    peer.habitat().seekHomeNow();
                }
            }
            // The meeting's result is one shared record; each side reads it and settles its own state on its own tick.
            ended=new Ended(mother.getUUID(),peer.getUUID(),brood!=null,newlyPaired,motherHeat,fatherHeat,contactTick,receivingRuleOwner,o.level().getGameTime());
            concludeContact(ended,peer,initiatingRuleOwner);
        }
    }

    /** What the contact came to, written once by the initiator at the peak and read by both sides; it is never edited afterwards. */
    private record Ended(UUID mother, UUID receiver, boolean conceived, boolean paired, boolean motherHeat, boolean fatherHeat, int ticks, UUID peerRuleOwner, long at) {}
    private Ended ended;
    /** A side that has not yet settled the meeting's result still sees it for this long (the peer reads it on its next tick). */
    private static final int ENDED_WINDOW=20;

    /** The meeting's result as the receiver perceives it from the initiator's record, until it has settled its own side. */
    private Ended pendingEnded() {
        var peer=o.target();
        if(o.task()!=Task.RECEIVE_COURT||peer==null)return null;
        var e=peer.family().courtship().ended;
        return e==null||settled==e||!o.entity().getUUID().equals(e.receiver())||o.level().getGameTime()-e.at()>ENDED_WINDOW?null:e;
    }
    private Ended settled;
    /** The meeting is over and this side still owes its own settling: nothing else may cut that tick short. */
    boolean concluding() { return pendingEnded()!=null; }

    /** Each side settles only itself: its breeding period, its relief, its reaction, its own rule breach, then ends its own court task. */
    private void concludeContact(Ended e, YukkuriEntity peer, UUID ruleOwner) {
        settleContact(e,peer,ruleOwner);
        o.stop();
    }
    private void settleContact(Ended e, YukkuriEntity peer, UUID ruleOwner) {
        var body=o.entity();settled=e;
        boolean mother=body.getUUID().equals(e.mother());
        if(e.conceived())body.agitation().completePair(mother,mother?e.motherHeat():e.fatherHeat());
        else if(e.paired()) {
            o.endBreedingPeriod();body.agitation().markRelieved(mother);
            Performances.play(body, "joy.match_intro", Facts.of("pair_formed").to(peer));
        } else {
            o.endBreedingPeriod();body.agitation().markRelieved(mother);
            Performances.play(body, "fear.pairing_fizzled", Facts.of(""));
        }
        if(o.task()==Task.COURT)o.completedContact(peer, false);else o.relievePentUp("sukkiri");
        boolean breached = body.pet().ownedBy(ruleOwner) && !body.pet().breedingPermitted(peer.getUUID())
                && body.pet().conscience().breach(HouseRule.NO_SUKKIRI);
        var motherBody=mother?body:peer;var fatherBody=mother?peer:body;
        GameplayLog.event(body,"family","courtship contact ended partner={} mother={} father={} ticks={} conceived={} unauthorized={}",
                peer.getUUID(),motherBody.getUUID(),fatherBody.getUUID(),e.ticks(),e.conceived(),breached);
        body.social().noteContact(peer);
        o.waitTicks(200);
    }

    /**
     * The round lives while the pair can really pair, while he is still walking back to a partner another goal took from him, or
     * while it is the refusal he came to hear (her partner still stands, so no pairing can come of it).
     */
    boolean stillWanted() {
        var peer=o.target();
        if(peer==null)return false;
        if(touching())return safeContact(peer);
        if(canReproduceWith(peer))return true;
        if(!declinedRound&&pairingAllowed(peer)&&singleApproachable(peer))return true;
        if(declinedRound)return declinedPairing(peer);
        return returning&&pairingAllowed(peer)&&inComebackRange(peer);
    }

    /** The candidate searches for an adult whose recorded partner still stands: her back is the whole of the answer. */
    boolean refusedPairing(YukkuriEntity other) {
        return declinedPairing(other)&&!refusedRecently(other.getUUID());
    }

    /** A pairing that only the ledger's standing partner blocks, both of them ready, in heat and free to answer. */
    private boolean declinedPairing(YukkuriEntity other) {
        var peerTask = other.family().task();
        boolean peerFree = peerTask == Task.NONE || peerTask == Task.RECEIVE_COURT && other.family().target() == o.entity();
        return peerFree && !standingPartner(o.entity())&&standingPartner(other)&&pairingAllowed(other,true)&&withinCourtReach(other)
                &&o.inBreedingPeriod()&&other.family().inBreedingPeriod();
    }

    /** A partner the ledger still holds as not dead: it blocks the pairing whether or not that partner is loaded right now. */
    private boolean standingPartner(YukkuriEntity other) {
        return hasOtherStandingPartner(other,o.entity());
    }
    private boolean hasOtherStandingPartner(YukkuriEntity body,YukkuriEntity other) {
        UUID mate=body.family().partner();
        if(mate==null||mate.equals(other.getUUID()))return false;
        var person=FamilyData.get(o.level()).person(mate);
        return person!=null&&person.status!=FamilyData.Status.DEAD;
    }

    /** He walks up to her and waits where she stands: her back is the answer he came for, and he reads it from her body. */
    private void approachPeer() {
        var me=o.entity();var peer=o.target();
        var toward=me.position().subtract(peer.position()).multiply(1,0,1);
        var nominal=peer.position().add((toward.lengthSqr()<1e-6?Vec3.ZERO:toward.normalize()).scale(ContactStand.courtRear(peer.getBbWidth(),me.getBbWidth())));
        var ground=SurfaceApproach.floor(me,nominal);
        var stand=reachableStand(peer,me,ground==null?nominal:ground,1.0,2.25);
        var result=approachWalk.tickAgainst("court_approach",me,stand,.8,
                ()->me.distanceToSqr(peer)<=2.25&&me.hasLineOfSight(peer),peer);
        if(result==IntentRunner.Result.EXHAUSTED){courtStopped("path_failed");o.stop();}
    }

    private void tickDeclined() {
        var peer=o.target();
        if(o.entity().distanceToSqr(peer)>2.25||!o.entity().hasLineOfSight(peer)) {
            approachPeer();
            return;
        }
        o.entity().getNavigation().stop();
        if(peer.family().task()!=Task.RECEIVE_COURT||peer.family().target()!=o.entity()) {
            if (peerJoinedDecline) {
                if (sawNotice) acceptedRefusal(peer);
                o.stop();
            }
            return;
        }
        peerJoinedDecline = true;
        float facing=(float)(Mth.atan2(o.entity().getZ()-peer.getZ(),o.entity().getX()-peer.getX())*Mth.RAD_TO_DEG)-90;
        double off=Math.abs(Mth.wrapDegrees(facing-peer.getYRot()));
        if(off<=REFUSAL_NOTICE)sawNotice=true;
        // She looked at him, then turned her back: that whole turn is the answer, and he gives up on her for days.
        if(sawNotice&&off>=REFUSAL_TURN) {
            GameplayLog.limited(o.entity(),"family","court.giveup",200,"court gave up reason=partner_alive partner={} turnFromFacing={}", () -> new Object[]{
                        peer.getUUID(),Math.round(off)});
            acceptedRefusal(peer);
            o.stop();
        }
    }

    /** Accepts the turn-away: brief sadness, a pause measured in days for this peer, and no further pressing. */
    private void acceptedRefusal(YukkuriEntity peer) {
        recordRefusal(peer.getUUID());
        var temp = o.entity().life().personality().temperament();
        o.entity().mind().feeling().courtshipRefused(PairingWish.refusalSorrow(temp));
        Performances.play(o.entity(), "fear.courtship_turned_away", Facts.of("courtship_refused").to(peer));
    }

    /** The paired adult's own answer: she looks at him, then turns her back and keeps one face until the turn is complete. */
    void tickDeclinedAnswer(FamilyLife leader) {
        o.entity().getNavigation().stop();
        var him=leader.entity();var me=o.entity();
        // Wait until the suitor is close enough to actually see the look and turn-away.
        if (me.distanceToSqr(him) > 2.25 || !me.hasLineOfSight(him)) {
            o.entity().getLookControl().setLookAt(him, 20, 20);
            return;
        }
        if(declineTicks++==0) {
            Performances.play(me, "vacant.pairing_decline", Facts.of(""));
            GameplayLog.limited(me,"family","court.refused.partner_alive",200,
                    "court refused reason=partner_alive partner={} distance={}", () -> new Object[]{
                        him.getUUID(),Math.round(me.distanceTo(him)*10)/10.0});
        }
        float toward=(float)(Mth.atan2(him.getZ()-me.getZ(),him.getX()-me.getX())*Mth.RAD_TO_DEG)-90;
        if(!refusalFaced) {
            // She notices him first, so the turn away that follows is a real turn and not a pose she was already in.
            if(Math.abs(Mth.wrapDegrees(toward-me.getYRot()))<=Face.FACE_ARRIVED)refusalFaced=true;
            else o.face(toward);
            return;
        }
        float away=Mth.wrapDegrees(toward+180);
        if(Math.abs(Mth.wrapDegrees(away-me.getYRot()))<=Face.FACE_ARRIVED)o.stop();
        else o.face(away);
    }

    /** Whether that individual's running round is a refusal it came to hear: the paired adult answers it. */
    static boolean askingForRefusal(YukkuriEntity other) {
        return other!=null&&other.family().task()==Task.COURT&&other.family().courtship().declinedRound;
    }

    /** Her round is the answer to a refusal he came to get: it stands without the pairing ever being possible. */
    boolean answeringDecline() {
        return o.target()!=null&&o.target().family().target()==o.entity()&&askingForRefusal(o.target());
    }

    /** The partner whose own work cut the last round short, once that blocking Goal has released and she is free, in reach and courtable again. */
    YukkuriEntity comeback() {
        if(failed==null||failed.receiverBlocker()==null)return null;
        var mate=o.level().getEntity(failed.peer());
        if(!(mate instanceof YukkuriEntity peer)||!peer.isAlive())return null;
        if(!o.inBreedingPeriod()||!peer.family().inBreedingPeriod()) {
            consumeComeback();return null;
        }
        return peer.moveOwner()!=failed.receiverBlocker()&&!peer.holdsExclusiveMove()
                &&peer.family().task()==Task.NONE&&inComebackRange(peer)&&pairingAllowed(peer)?peer:null;
    }

    /** Consumed before the new round's permission roll, including a denied roll. */
    String consumeComeback() {
        var goal=failed.receiverBlocker();
        failed=new FailedCourt(failed.peer(),failed.from(),failed.to(),failed.heat(),failed.ready(),null);
        return goal==null?null:goal.toString();
    }

    /** All initiator entries share one start after allowCourt; receiver entries join that existing round. */
    void beginRound(boolean declined,String releasedGoal) {
        resetAttempt();declinedRound=declined;returning=releasedGoal!=null;
        if(!declined) {
            initiatorMother=FamilyData.chooseMother(o.entity(),o.target())==o.entity();
            if(o.canAddStalkWhileCarrying()&&o.target()!=null&&canAffordCarry(o.target()))
                affordedPeer=o.target().getUUID();
        }
        if(returning)GameplayLog.event(o.entity(),"family","courtship comeback partner={} distance={} releasedGoal={}",
                o.target().getUUID(),Math.round(o.entity().distanceTo(o.target())*10)/10.0,releasedGoal);
    }
    void beginReceiving() {
        resetAttempt();
        if(o.canAddStalkWhileCarrying()&&o.target()!=null&&canAffordCarry(o.target()))
            affordedPeer=o.target().getUUID();
    }

    /** In sight and within reach for the walk back; the court's own contact still needs the touch range. */
    private boolean inComebackRange(YukkuriEntity peer) {
        return o.entity().distanceToSqr(peer)<=COMEBACK_RANGE*COMEBACK_RANGE&&o.entity().hasLineOfSight(peer);
    }

    void courtStopped(String reason){
        var peer=o.target();
        var mother=peer==null?null:mother(o.entity(),peer);var father=mother==null?null:mother==o.entity()?peer:o.entity();
        GameplayLog.limited(o.entity(),"family","court.stop."+reason,200,
                "courtship stopped reason={} partner={} nearTicks={} contactTicks={} requiredTicks={} distance={} rearDistance={} fatherNavDone={} receiverGoal={}", () -> new Object[]{
                    reason,peer==null?null:peer.getUUID(),courtNearTicks,courtContactTicks,requiredTicks(),
                    peer==null?null:Math.round(o.entity().distanceTo(peer)*100)/100.0,
                    mother==null?null:Math.round(Math.sqrt(father.distanceToSqr(rearStand(mother,father)))*100)/100.0,
                    father==null?null:father.getNavigation().isDone(),peer==null?null:peer.moveOwner()});
    }

    void tickReceiver() {
        var result=pendingEnded();
        if(result!=null){concludeContact(result,o.target(),result.peerRuleOwner());return;}
        if(o.target().family().task()!=Task.COURT||o.target().family().target()!=o.entity()
                ||!canReceive()){o.stop();return;}
        var leader=o.target().family();
        var court=leader.courtship();
        if(court.declinedRound){tickDeclinedAnswer(leader);return;}
        if(court.courtNearTicks<COURT_ACCEPT_TICKS) {
            o.entity().getNavigation().stop();o.entity().getLookControl().setLookAt(o.target(),20,20);return;
        }
        if(court.courtContactTicks==0)court.tickRearApproach(o,leader);
        else court.faceRearContact(o,leader);
    }

    boolean canReceive() {
        return touching()?safeContact(o.target()):canReproduceWith(o.target())||answeringDecline();
    }
}
