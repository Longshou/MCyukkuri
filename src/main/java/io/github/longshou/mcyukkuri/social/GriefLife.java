package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.mind.GriefMath;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence.Fix;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * The living side of death (docs/FEATURES.md). Komicolle's overview ends on the dying wish "还想继续慢慢来……"
 * and the 'dying words' of a yukkuri; the rest below is project design. There is no grave visiting: nobody walks to a body or a grave to mourn
 * (user ruling 2026-10-18); the dead only reek (body/RemainsRot).
 * <ul>
 * <li>Last words: {@link #dying} hooks {@code BodyLife.DYING_LISTENERS}. A dying individual with kin within ten blocks says its last words to
 *     them ({@code dying_kin}); the kin cry and are unsettled ({@code kin_dying}); WoundComfort lets them walk up to touch the dying one. A parent dying near a starving child instead
 *     gives that child its body ("please eat me", {@link SelfOffering}), a different event chain.</li>
 * <li>Protection: an adult whose own child is the target of a chasing predator may draw the chase onto itself. The choice is
 *     from its character, relation, fear and condition; changing the target only gives the real chase a different prey.</li>
 * </ul>
 */
public final class GriefLife {
    private final YukkuriEntity entity;
    private int sacrificeWait;
    private record Danger(UUID predator, UUID child) {}
    private final Set<Danger> decidedDangers = new HashSet<>();
    private String danger = "none", decision = "waiting", physicalBlock = "none";
    private int chance;
    private boolean decided;
    private YukkuriEntity challenger, protectedChild;
    /** The endangered children she tries one after another when the taunt begins; the one the hunter takes up becomes {@link #protectedChild}. */
    private List<YukkuriEntity> endangeredChildren = List.of();
    private int protectTicks, tauntTicks;
    private long unseenSince;
    /** The hunter she last drew onto herself (a diversion); while {@link #sacrificeWait} runs that was her choice for this danger. */
    private UUID drawn;
    private boolean protecting;
    /** Set when {@link #consider} defers to a carry flight; {@link #clock} reconsiders once that flight actually bound and ended,
     *  or after {@link #PENDING_CARRY_GRACE} ticks if it never bound at all (a goal-arbitration miss, not a real attempt). */
    private YukkuriEntity pendingCarryPredator;
    /** True once {@code carry().bound()} has been observed true since the deferral: only then does {@code bound()==false} mean "ended". */
    private boolean pendingCarrySeen;
    private long pendingCarryArmedAt;
    /** Common-sense trigger only (no foresight): a predator visibly hunting and this close to the child's last known position. */
    private static final double MENACE_RANGE = 8;
    /** How long the approaching parent may lose sight of a predator that has not yet been diverted before giving up. */
    private static final int UNSEEN_BOUND = 60;
    /** A deferred carry turn that never binds within this many ticks (goal arbitration missed it) is given up on, not waited out forever. */
    private static final int PENDING_CARRY_GRACE = 10;
    public boolean protecting() { return challenger != null; }
    /**
     * She drew this hunter off her young onto herself (a taunt it took up) and is still within the wait that follows it: drawing it
     * off was her one choice for this danger, so her flight leads it away and does not turn back to gather the young it was after.
     */
    public boolean drew(UUID threat) { return threat != null && sacrificeWait > 0 && threat.equals(drawn); }
    public String activity() { return protecting ? (tauntTicks > 0 ? Behaviors.PROTECT_TAUNT : Behaviors.PROTECT_APPROACH) : null; }

    public GriefLife(YukkuriEntity entity) { this.entity = entity; }

    /** Ticks of the protect-taunt clip (moment table) up to its authored flee marker. */
    private static int tauntHoldTicks() {
        var clip = ClipMarkers.of(Moments.clip(EcologyPresentation.moment(Behaviors.PROTECT_TAUNT)));
        return clip.ticks("flee", clip.length());
    }

    private ServerLevel level() { return (ServerLevel) entity.level(); }
    /** Read-only status detail; a danger is rolled once, then retained until that exact chase ends. */
    public String describe() {
        return "danger=" + danger + " decision=" + decision + " chance=" + chance
                + " physical_block=" + physicalBlock + " cooldown=" + sacrificeWait + " decided=" + decided
                + " phase=" + activity() + " elapsed=" + protectTicks + " tauntTicks=" + tauntTicks;
    }

    // ---- last words ------------------------------------------------------------------------------------------------------------
    /** BodyLife.DYING_LISTENERS: called once when a body starts dying. */
    public static void dying(YukkuriEntity dying, String cause, int ticks) {
        if (!(dying.level() instanceof ServerLevel level)) return;
        var kin = Senses.witnesses(level, dying.getEyePosition(), null, Cue.DYING_CRY, dying).stream().map(Senses.Witness::body)
                .filter(other -> kinOf(level, dying, other) && other.life().canRecognize(dying))
                .sorted(Comparator.comparingDouble(dying::distanceToSqr)).toList();
        if ("offering".equals(cause) || dying.offering().dedicate()) {
            // "Please eat me": the offering line replaces the ordinary last words; the other kin still grieve.
            String giveFace = dying.offering().giveStartFace();
            dying.forceReaction(giveFace, "offer_give", FaceRules.Tier.ofTicks(ticks));
            boolean shown = dying.reactingTo("offer_give");
            dying.offering().markGiveShown(shown);
            if (!"offering".equals(cause)) {
                GameplayLog.event(dying, "offering", "phase=GIVE recipient={} line=offer_give shown={} dying={} cause={}",
                        dying.offering().recipient(), shown, dying.body().dying(), cause);
            }
            var recipient = dying.offering().recipient();
            int m = 0;
            for (var other : kin) {
                if (m++ >= 4) break;
                float bond = Bonds.bondStrength(other, dying.getUUID(), dying.family().partner());
                float scale = GriefMath.dyingMag(1f, other.getUUID().equals(recipient));
                if (bond > 0 && scale > 0) other.mind().emotionalBlow(bond, 1.1f, 1f, scale, false, "kin_dying",
                        GriefMath.kinLossId(dying.getUUID()), null);
                other.mind().feeling().dyingKin(dying.getUUID());
                if (!other.getUUID().equals(recipient) && !other.mind().feeling().coldTo(dying.getUUID()))
                    other.showReactionDelayed(other.mind().feeling().sorrowFace(), "kin_dying", 100, 50 + m * 6);
            }
            GameplayLog.event(dying, "grief", "offering witnessed recipient={} kin={} cause={}",
                    recipient, kin.stream().limit(4).map(YukkuriEntity::getUUID).toList(), cause);
            return;
        }
        if (kin.isEmpty()) return;
        // The words to the kin stand in for the plain 'dying' line, from the first tick, so nothing cuts them short.
        Performances.play(dying, "sad.dying_last_words", Facts.of("dying_kin"));
        GameplayLog.event(dying, "grief", "last words kin={} cause={}",
                kin.stream().limit(4).map(YukkuriEntity::getUUID).toList(), cause);
        int n = 0;
        for (var other : kin) {
            if (n++ >= 4) break;
            float bond = Bonds.bondStrength(other, dying.getUUID(), dying.family().partner());
            float scale = GriefMath.dyingMag(1f, false);
            if (bond > 0 && scale > 0) other.mind().emotionalBlow(bond, 1.1f, 1f, scale, false, "kin_dying",
                    GriefMath.kinLossId(dying.getUUID()), null);
            other.mind().feeling().dyingKin(dying.getUUID());
            other.woundComfort().noticeDying();
            // A body cold toward the dying one shows no sorrow (G6); its own bereave beat follows at the death.
            if (!other.mind().feeling().coldTo(dying.getUUID()))
                other.showReactionDelayed(other.mind().feeling().sorrowFace(), "kin_dying", 100, 50 + n * 6);
        }
    }
    /** Partner, parent, child or sibling by recorded care relations. */
    static boolean kinOf(ServerLevel level, YukkuriEntity a, YukkuriEntity b) {
        return Bonds.careOrMate(a, b);
    }
    // ---- sacrifice and the grief clock ---------------------------------------------------------------------------------------------
    /**
     * Every tick from the entity: keeps the already-engaged challenge's short approach timeout, and reconsiders a decline made
     * for {@link #consider}'s carry turn once that carry flight actually bound and then ended ({@code carry().bound()} true, then
     * false again), rather than waiting out the ordinary alarm/panic cooldown. Carrying is never second-guessed while still under
     * way (bound() true). A deferral whose carry never bound at all (lost the goal-arbitration tick entirely) is given up on after
     * {@link #PENDING_CARRY_GRACE} ticks instead of stalling protection forever.
     */
    public void clock() {
        if (entity.level().isClientSide) return;
        if (sacrificeWait > 0) sacrificeWait--;
        if (challenger != null) {
            if (!protecting) {
                // Approaching but not yet taunting: give up if it drags on, the predator died, or it stopped hunting anything (observable; never reads its target).
                if (++protectTicks > 40 || !challenger.isAlive() || !challenger.predator().huntingNow()) {
                    challenger = protectedChild = null; endangeredChildren = List.of(); decision = "approach_unavailable";
                }
            }
            return;
        }
        if (pendingCarryPredator == null) return;
        boolean bound = entity.family().carry().bound();
        if (bound) { pendingCarrySeen = true; return; }
        if (!pendingCarrySeen && entity.level().getGameTime() - pendingCarryArmedAt < PENDING_CARRY_GRACE) return;
        var predator = pendingCarryPredator;
        pendingCarryPredator = null; pendingCarrySeen = false;
        if (predator.isAlive() && Senses.sees(entity, predator)) consider(predator, false);
    }
    /**
     * Called from {@code ThreatReaction.scan()} before a sighted predator would trigger an ordinary flee: common-sense inference
     * only (AGENTS.md §3 目击原则), never a read of the predator's own target. Checks whether this parent's remembered child
     * ({@code perception/CompanionMemory}) is endangered by a visibly hunting predator close to where it was last seen; declines when
     * sacrifice is unavailable, nothing is endangered, or a carryable young is at hand (M1: {@code ParentCarry} takes its turn —
     * never a closing-time forecast, only the real outcome matters: see {@link #clock}). Returns true once protection is accepted
     * or already under way, so the caller skips the flee.
     */
    public boolean consider(LivingEntity predator) { return consider(predator, true); }

    /**
     * The one entry of every predator-caused flight that is not the sight scan (panic from a cry or a blow, a heard warning):
     * protection gets its offer exactly as in {@code ThreatReaction.scan} (a carry that can really lift gets the first try, protection is
     * reconsidered once it ends empty), and only when it is not accepted the carry flight starts. Returns true when protecting.
     */
    public boolean protectOrFlee(String cause, Fix threat) {
        // Protection weighs a hunter she sees; a danger only remembered is fled from, not answered.
        if (threat.perceived() && consider(threat.live())) {
            entity.setPanicTicks(0);
            return true;
        }
        if (!drew(threat.id())) entity.family().carry().startFlight(cause, threat);
        return false;
    }

    /** {@code allowCarryTurn=false} is {@link #clock}'s one reconsideration after a deferred carry flight actually ended: it never
     *  defers a second time, so a carryable young still sitting unclaimed cannot stall both systems forever. */
    private boolean consider(LivingEntity predator, boolean allowCarryTurn) {
        if (challenger != null) return true;
        if (!(predator instanceof YukkuriEntity hunter) || sacrificeWait > 0) return false;
        if (!YukkuriConfig.SACRIFICE.get() || !entity.isAlive() || !entity.family().adult() || entity.body().dying() || entity.life().isSleeping()
                || entity.profile().dangerToYukkuri() || entity.profile().houseBody() || entity.inert()
                || entity.isPassenger() || entity.isOnFire() || entity.isInWaterOrBubble()
                || entity.isCommandPlaying() || entity.operations().active()
                || entity.family().carryingOrLifting() || entity.kinWitness().engaged()) {
            danger = "none"; decision = "unavailable"; chance = 0; physicalBlock = protectBlock(); decided = false;
            return false;
        }
        if (!hunter.predator().huntingNow()) {
            decidedDangers.removeIf(d -> d.predator().equals(hunter.getUUID()));
            danger = "none"; decision = "waiting"; chance = 0; decided = false;
            return false;
        }
        // Every remembered child (plus a seen expecting/weak mate) the hunter menaces, nearest first.
        // Refresh the shared sight scan before judging protection so a parent seeing a hunter right after release does not skip its young.
        if (Senses.awake(entity)) entity.family().headcount().look();
        UUID firstId = null;
        var endangered = new ArrayList<YukkuriEntity>();
        for (var entry : entity.family().headcount().protectedChildren()) {
            if (!menaces(hunter, entry) || !(level().getEntity(entry.id()) instanceof YukkuriEntity kid) || !kid.isAlive()) continue;
            if (firstId == null) firstId = entry.id();
            endangered.add(kid);
        }
        var mateId = entity.family().partner();
        if (mateId != null && level().getEntity(mateId) instanceof YukkuriEntity mate && mate.isAlive()
                && (mate.family().pregnant() || mate.family().laboring() || mate.body().weak())
                && entity.life().canRecognize(mate) && Senses.sees(entity, mate)
                && (hunter.predator().pursuing() || hunter.distanceToSqr(mate.position()) <= MENACE_RANGE * MENACE_RANGE)) {
            if (firstId == null) firstId = mateId;
            endangered.add(mate);
        }
        if (firstId == null) {
            // A dead or unloaded entry must not lock out a later, still-living sibling under the same predator (M4): none is endangered now.
            danger = "none"; decision = "waiting"; chance = 0; decided = false;
            return false;
        }
        if (allowCarryTurn && entity.family().carry().flightCandidate()) {
            // Arm once per hunter: the 5-tick threat scan must not refresh the grace, or a carry that never binds would block protection forever.
            if (pendingCarryPredator != hunter) {
                pendingCarryPredator = hunter; pendingCarrySeen = false; pendingCarryArmedAt = entity.level().getGameTime();
            }
            danger = "none"; decision = "carry_turn"; chance = 0; decided = false;
            return false;
        }
        var child = endangered.getFirst();
        var dangerKey = new Danger(hunter.getUUID(), firstId);
        danger = "#" + hunter.getId() + "->child#" + firstId;
        physicalBlock = protectBlock();
        chance = protectChance();
        if (decidedDangers.contains(dangerKey)) { decided = true; return false; }
        decidedDangers.add(dangerKey);
        decided = false; decision = "pending";
        int roll = entity.getRandom().nextInt(100);
        GameplayLog.event(entity, "grief", "protection decision predator={} child={} chance={} roll={} physicalBlock={} nutrition={} energy={} health={}",
                hunter.getUUID(), firstId, chance, roll, physicalBlock, entity.life().nutrition(), entity.life().energy(), entity.getHealth());
        if (roll >= chance) {
            entity.life().personality().decided("protect_child_declined");
            decision = "declined"; decided = true;
            return false;
        }
        if (!physicalBlock.equals("none")) {
            decision = "divert_blocked"; decided = true;
            GameplayLog.event(entity, "grief", "protection diversion refused predator={} child={} chance={}", hunter.getUUID(), firstId, chance);
            return false;
        }
        entity.family().carry().yieldForProtection();
        challenger = hunter; protectedChild = child; endangeredChildren = endangered; protectTicks = tauntTicks = 0; unseenSince = 0;
        entity.life().personality().decided("protect_child");
        decision = "approaching"; decided = true;
        GameplayLog.event(entity, "grief", "protection approach predator={} child={} chance={}", hunter.getUUID(), firstId, chance);
        return true;
    }
    /** Common-sense trigger only: the hunter is visibly in the air (an airborne predator's own attack posture) or close to where the child was last seen. */
    private boolean menaces(YukkuriEntity hunter, CompanionMemory.Entry remembered) {
        return hunter.predator().pursuing() || hunter.distanceToSqr(remembered.lastPos()) <= MENACE_RANGE * MENACE_RANGE;
    }
    /**
     * Project initial values for a parent deciding whether to put itself between its child and a current hunt.
     * A panic is an immediate fear signal, but never a hard veto: a willing parent may still choose a physically possible diversion. The actual predator remains free to reject the new target or catch it afterwards.
     */
    private int protectChance() {
        var personality = entity.life().personality();
        if (!protectBlock().equals("none")) return 0;
        return Math.round(100 * personality.helpProbability(true, true));
    }
    private String protectBlock() {
        if (entity.life().nutrition() < 15) return "nutrition";
        if (entity.life().energy() < 15) return "energy";
        if (entity.body().healthRatio() < .35f) return "health";
        return "none";
    }
    public Goal goal() { return new ProtectionGoal(); }
    private final class ProtectionGoal extends Goal {
        ProtectionGoal() { setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK)); }
        @Override public boolean canUse() { return challenger != null && valid(); }
        /** Ends on the 160-tick cap, the predator going unseen for a short bound, or a successful divert (M3: no target read). */
        private boolean valid() {
            return entity.isAlive() && !entity.inert() && !entity.body().dying() && !entity.isPassenger()
                    && !entity.isOnFire() && !entity.isInWaterOrBubble() && !entity.isCommandPlaying() && !entity.operations().active()
                    && challenger != null && challenger.isAlive() && protectedChild != null && protectedChild.isAlive()
                    && protectTicks < 160 && protectBlock().equals("none")
                    && (decision.equals("diverted") || unseenSince == 0 || entity.level().getGameTime() - unseenSince < UNSEEN_BOUND)
                    && (!protecting || !entity.isPanicking());
        }
        @Override public boolean canContinueToUse() { return valid(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() { protecting = true; unseenSince = 0; approach.stop(); entity.beginProtectionApproach(); entity.life().interrupt(); }
        private final GoTo.Travel approach = new GoTo.Travel();
        @Override public void tick() {
            protectTicks++;
            boolean seen = Senses.sees(entity, challenger);
            // Where she last perceived the hunter is her own threat evidence: she walks to that point while it is out of sight, never to where it is.
            var fix = entity.status().reactions().threat().remembered();
            var at = seen ? challenger.position() : fix != null && fix.id().equals(challenger.getUUID()) ? fix.at() : null;
            if (at != null) entity.getLookControl().setLookAt(at.x, at.y + 1, at.z, 30, 30);
            if (seen) unseenSince = 0;
            else if (unseenSince == 0) unseenSince = entity.level().getGameTime();
            if (decision.equals("diverted")) {
                // The frightened puff holds until its clip's own flee beat (its nerve gives as it glances away), then it runs: away from
                // the hunter without passing where her child stands, so the chase she drew goes with her (the den lead-away's own shield).
                if (++tauntTicks >= tauntHoldTicks()) {
                    entity.status().reactions().threat().flight().shield(challenger.getUUID(), protectedChild);
                    entity.fleeFrom(challenger);
                    protectTicks = 160;
                }
                return;
            }
            // Ground distance: a hunter stooping at the child is 4-5 blocks above the defender, and the puff must still reach it.
            if (entity.position().subtract(challenger.position()).horizontalDistanceSqr() > 36 || !seen) {
                tauntTicks = 0;
                if (at != null) {
                    Vec3 ground = new Vec3(at.x, entity.getY(), at.z);
                    Vec3 stand = SurfaceApproach.floor(entity, ground);
                    if (stand == null) stand = ground;
                    if (approach.admits(entity, stand)) {
                        var target = challenger;
                        var res = approach.tick("grief_protect", entity, stand, 1.15,
                                () -> Senses.sees(entity, target) && entity.position().subtract(target.position()).horizontalDistanceSqr() <= 36);
                        if (res == IntentRunner.Result.EXHAUSTED || res == IntentRunner.Result.LOST) {
                            decision = "approach_blocked";
                            protectTicks = 160;
                        }
                    }
                }
                return;
            }
            approach.stop();
            SurfaceApproach.halt(entity);
            SurfaceApproach.face(entity,SurfaceApproach.yaw(entity.position(),challenger.position()));
            boolean first = ++tauntTicks == 1;
            // She cannot know which child the hunter is after (it is not hers to read): the one it answers to is found by trying each.
            boolean diverts = false;
            for (var kid : endangeredChildren) {
                if (!kid.isAlive() || !challenger.predator().divert(entity, kid)) continue;
                protectedChild = kid; diverts = true;
                break;
            }
            if (first) {
                decision = "taunting";
                // The one who draws the predator off says so ("I'll lead it away, run!"); a taunt it ignores is only the puff at it.
                Performances.play(entity, "sad.protect_taunt", Facts.of(diverts ? "sacrifice" : "protect_taunt_predator"));
                GameplayLog.event(entity,"grief","protection taunt predator={} child={} distance={}",challenger.getUUID(),protectedChild==null?null:protectedChild.getUUID(),entity.distanceTo(challenger));
            }
            if (diverts) {
                decision = "diverted"; sacrificeWait = 3600; drawn = challenger.getUUID();
                Performances.play(challenger, "anger.protect_angered", Facts.of("protect_angered"));
                int affinity = YukkuriWorldData.get(level()).affinity(protectedChild.getUUID(),entity.getUUID());
                var t = protectedChild.life().personality().temperament();
                String response = affinity >= 40 && !t.is(Gate.HARSH) ? "child_worry_parent"
                        : t.is(Gate.SELFISH) ? "protect_child_selfish" : "child_flee_diverted";
                Performances.play(protectedChild, "sad.protect_child_worry", Facts.of(response).band(affinity >= 40 ? "caring" : "startled"));
                GameplayLog.event(entity,"grief","protection diverted predator={} child={} affinity={} friendliness={} response={} selfish={}",
                        challenger.getUUID(),protectedChild.getUUID(),affinity,t.friendliness(),response,String.format(Locale.ROOT, "%.2f", t.selfish()));
            } else {
                decision = "divert_blocked"; protectTicks = 160;
                GameplayLog.event(entity,"grief","taunt refused predator={} state={}",challenger.getUUID(),challenger.predator().describe());
            }
        }
        @Override public void stop() {
            if (!decision.equals("diverted")) {
                decision = "interrupted";
                GameplayLog.event(entity,"grief","protection interrupted ticks={} predator={} child={}",protectTicks,challenger==null?null:challenger.getUUID(),protectedChild==null?null:protectedChild.getUUID());
            }
            approach.stop();
            challenger = protectedChild = null; endangeredChildren = List.of(); protecting = false; tauntTicks = 0; unseenSince = 0;
            entity.getNavigation().stop();
        }
    }
}
