package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.CloseIn;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.social.StrikeCheck;
import io.github.longshou.mcyukkuri.social.StrikeWindup;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.settlement.SettlementSociety;
import io.github.longshou.mcyukkuri.status.YukkuriStatus;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.DriveWeights;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.List;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.perception.Senses;

/**
 * "Sanction" (制裁) is bullying, not killing (user correction 2026-10-18, overruling the earlier reading of komicolle 40720
 * No.11518829): executors gang up on the accused, declare it, then push it about, bite it, take its food and finally chase
 * it away. The sanction never aims at death: bites stop while the accused is badly hurt ({@link #HEALTH_FLOOR}) and the last
 * act attempts to drive it off; an able victim may resist. It may still die of what it already had (old wounds, leaking filling); that is logged as a
 * death during a sanction, not as an execution.
 *
 * <p>Root cause: a yukkuri without its accessory is despised by everyone who cannot recognise it ({@link Contempt},
 * {@link Recognition}); the harsh among them sanction it ({@code hatless}), and a horribly hurt hatless one is driven off as a
 * monster ({@code monster}). Other grounds: the non-yukkuri frenzy, and the community rules ({@link #request}, through
 * {@code settlement.Sanction}).
 *
 * <p>Who takes part: real adults that see the accused, harsh enough, sound and free. For hatless grounds only those that
 * cannot recognise it (kin included: a parent that does not know its hatless child bullies it like any other); whoever does
 * recognise it stays out. For a rule offence by a recognised individual, its own close kin (parents, children, partner) stay
 * out. Pets, owned, house and predator yukkuri are never sanctioned. Numbers are project design.
 */
public final class Sanction {
    /** One shared case may produce one real bullying bite; the group must not stack a guaranteed bite per executor. */
    public record Case(UUID target, String reason, UUID accuser, long since, boolean damaged) {}
    private static final Map<ServerLevel, Map<UUID, Case>> CASES = new WeakHashMap<>();
    /** Per-dimension deadlines survive unloading and restarting, including a finish after the victim's last entity save. */
    private static final class Respite extends SavedData {
        private final Map<UUID, Long> until = new HashMap<>();
        static Respite get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(new Factory<>(Respite::new, Respite::load), "mcyukkuri_sanction_respite");
        }
        void grant(UUID target, long deadline) { until.put(target, deadline); setDirty(); }
        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            var list = new ListTag();
            until.forEach((id, deadline) -> {
                var entry = new CompoundTag(); entry.putUUID("Target", id); entry.putLong("Until", deadline); list.add(entry);
            });
            tag.put("Respite", list); return tag;
        }
        static Respite load(CompoundTag tag, HolderLookup.Provider registries) {
            var data = new Respite();
            for (var value : tag.getList("Respite", 10)) {
                var entry = (CompoundTag) value;
                if (entry.hasUUID("Target")) data.until.put(entry.getUUID("Target"), entry.getLong("Until"));
            }
            return data;
        }
    }
    /** Reasons that come from not recognising a hatless individual (or a broken mind), not from a judged offence. */
    public static final Set<String> SPONTANEOUS = Set.of("hatless", "monster", "non_yukkuri");
    /** A bullying bite causes a small tear without taking a mouthful. */
    public static final float BITE = 1.5f;
    /** No bite while the accused has this share of health or less (or is weak, dying, or its core is hurt). */
    public static final float HEALTH_FLOOR = .5f;
    /** Ticks between acts; acts per executor before it drives the accused off; give up after; executors at most; chase range. */
    public static final int ACT_INTERVAL = 30, ACTS = 5, GIVE_UP_TICKS = 2400, MAX_EXECUTORS = 3, CHASE_RANGE = 24;
    public static final int RESPITE_TICKS = 6000;

    private final YukkuriEntity entity;
    private YukkuriEntity target;
    private String reason = "";
    /** Where this body took the case up: the accused is driven off once it is {@link #CHASE_RANGE} from there. */
    private Vec3 ground = Vec3.ZERO;
    private int ticks, declareTicks, scanWait, acts;
    private final CloseIn closeIn;
    private final StrikeWindup sanctionWindup = new StrikeWindup();
    private boolean declared, snatched;
    /** The case this body carried out last (its accused and the case's start): it does not take the same case up again. */
    private UUID servedTarget;
    private long servedSince;
    /** A frenzied peer the clock saw (see {@link #notice}), and when. */
    private UUID noticed;
    private long noticedAt;
    private static final int NOTICE_TICKS = 200;
    private final DriveGoal goal;

    public Sanction(YukkuriEntity entity) {
        this.entity = entity;
        closeIn = new CloseIn(entity);
        goal = new Executor();
        scanWait = 100 + entity.getRandom().nextInt(200);
    }
    public static boolean enabled() { return YukkuriConfig.SANCTION.get(); }
    private static Map<UUID, Case> cases(ServerLevel level) { return CASES.computeIfAbsent(level, k -> new HashMap<>()); }
    public static void forget(ServerLevel level, Set<UUID> ids) {
        cases(level).entrySet().removeIf(e -> ids.contains(e.getKey()) || ids.contains(e.getValue().accuser));
        var respite = Respite.get(level);
        if (respite.until.keySet().removeAll(ids)) respite.setDirty();
    }
    /** The hatless / monster / frenzy grounds of {@code reason}. */
    public static boolean spontaneous(String reason) { return SPONTANEOUS.contains(reason); }

    // ---- interface for settlement rules and contempt -----------------------------------------------------------------
    /**
     * Ask for {@code target} to be sanctioned (bullied) for {@code reason}: {@code hatless}, {@code monster},
     * {@code non_yukkuri}, or a rule offence such as {@code theft}, {@code killed_kin}, {@code defied_leader}. The accuser, when
     * able, takes part; up to {@link #MAX_EXECUTORS} executors in all are drawn from adults that see the accused.
     * @return true when at least one executor took the case.
     */
    public static boolean request(YukkuriEntity target, String reason, YukkuriEntity accuser) {
        if (!enabled() || !(target.level() instanceof ServerLevel level) || !eligibleTarget(target)) return false;
        if (nakedGround(reason) && Recognition.junkCovered(target)) return false;
        if (spontaneous(reason) && Respite.get(level).until.getOrDefault(target.getUUID(), 0L) > level.getGameTime()) return false;
        // The case is opened as a record; the executors come to it on their own (each body offers carrying it out, see Executor).
        int willing = (accuser != null && executor(accuser, target, reason) ? 1 : 0) + (int) level.getEntitiesOfClass(YukkuriEntity.class, target.getBoundingBox().inflate(10),
                e -> e != target && e != accuser && executor(e, target, reason) && Senses.sees(e, target)).size();
        if (executorsOf(target) + willing == 0) return false;
        var existing = cases(level).get(target.getUUID());
        if (existing == null || lapsed(level, target, existing)) {
            cases(level).put(target.getUUID(), new Case(target.getUUID(), reason, accuser == null ? null : accuser.getUUID(), level.getGameTime(), false));
            GameplayLog.event(target, "sanction", "case opened reason={} willing={} accuser={}", reason, willing, accuser == null ? null : accuser.getUUID());
        }
        return true;
    }
    /** The open case against this individual, or null. */
    public static Case judged(YukkuriEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return null;
        var c = cases(level).get(target.getUUID());
        return c == null || lapsed(level, target, c) ? null : c;
    }
    /** A case nobody carries out any more has lapsed (the executors gave up or the accused escaped): every reader treats it as closed, none of them edits the record. */
    private static boolean lapsed(ServerLevel level, YukkuriEntity target, Case c) {
        return level.getGameTime() - c.since() > GIVE_UP_TICKS + 200 && executorsOf(target) == 0;
    }
    private static boolean nakedGround(String reason) { return reason.equals("hatless") || reason.equals("monster"); }

    /** Close the live case whose grounds the cover answers; each executor on those grounds ends on its own ({@code valid()}). */
    public static void covered(YukkuriEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return;
        var open = cases(level).get(target.getUUID());
        if (open != null && nakedGround(open.reason())) cases(level).remove(target.getUUID());
    }
    private static boolean hasDamaged(YukkuriEntity target) {
        var c = judged(target);
        return c != null && c.damaged();
    }
    private static void recordDamage(YukkuriEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return;
        var c = cases(level).get(target.getUUID());
        if (c != null && !c.damaged()) cases(level).put(target.getUUID(), new Case(c.target(), c.reason(), c.accuser(), c.since(), true));
    }
    /** Pets, owned, house and predator yukkuri are outside the community's law. */
    public static boolean eligibleTarget(YukkuriEntity t) {
        return t.isAlive() && !t.isRemoved() && YukkuriStatus.identity(t).free() && !t.profile().dangerToYukkuri() && !t.profile().houseBody();
    }
    private static int executorsOf(YukkuriEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return 0;
        return (int) level.getEntitiesOfClass(YukkuriEntity.class, target.getBoundingBox().inflate(24), e -> e.sanction().target == target).size();
    }
    /** Parent, child or partner. */
    private static boolean closeKin(YukkuriEntity e, YukkuriEntity target) {
        return e.level() instanceof ServerLevel level && (Bonds.careOrMate(e, target));
    }
    /** A sound, free, harsh adult that would carry it out (see the class comment for who stays out). */
    static boolean executor(YukkuriEntity e, YukkuriEntity target, String reason) {
        if (e == target || !Participation.can(e, Participation.Kind.DUTY, true) || !e.family().adult()
                || !YukkuriStatus.identity(e).free() || e.profile().dangerToYukkuri()
                || e.profile().houseBody() || e.body().weak() || e.grieving()
                || e.body().healthRatio() < .6f || BodyAbility.frail(e)
                || e.sanction().target != null && e.sanction().target != target) return false;
        if (!e.life().personality().temperament().is(Gate.HARSH)) return false;
        // A slave kept by the group is no stranger to it: the group's own harshness toward it is the pit mockery, not a beating.
        if (reason.equals("hatless") && SettlementSociety.sparesHatlessBlame(e, target)) return false;
        boolean knows = Recognition.recognizes(e, target);
        if (nakedGround(reason)) return Recognition.unrecognizedHatless(e, target);
        // Close kin who know it stay out: a broken peer is bullied by harsh non-kin only.
        if (reason.equals("non_yukkuri")) return (target.settlement().groupId() == null || SettlementSociety.sameGroup(e, target)) && !(knows && closeKin(e, target));
        // A judged offence: the community carries it out; whoever knows the accused as its own close kin stays out.
        if (target.settlement().groupId() != null && !(SettlementSociety.sameGroup(e, target) && SettlementSociety.accepted(e))) return false;
        return !(knows && closeKin(e, target));
    }

    // ---- executor ------------------------------------------------------------------------------------------------
    public YukkuriEntity target() { return target; }
    public String reason() { return reason; }
    public boolean active() { return target != null; }
    public String activityFace() { return active() ? StateOverrides.activity("sanction.stare") : ""; }
    public String activity() { return target == null ? Behaviors.IDLE : !declared ? Behaviors.SANCTION_APPROACH : declareTicks > 0 ? Behaviors.SANCTION_DECLARE : Behaviors.SANCTION_BULLY; }
    public String describe() {
        var c = judged(entity);
        return (target == null ? "none" : "bullying #" + target.getId() + " for " + reason + " acts=" + acts + "/" + ACTS + " ticks=" + ticks)
                + (c == null ? "" : " accused=" + c.reason());
    }
    /** The body takes the open case up: its own decision to carry it out. False when it would rather hunt the accused or the case is full. */
    private boolean take(Case open) {
        if (!(entity.level() instanceof ServerLevel level) || !(level.getEntity(open.target()) instanceof YukkuriEntity accused)
                || executorsOf(accused) >= MAX_EXECUTORS) return false;
        // The peek already read that it would not rather hunt the accused; only the hunt's own start is committed here.
        target = accused; reason = open.reason(); ground = accused.position(); ticks = 0; acts = 0; declared = false; declareTicks = 0; snatched = false;
        return true;
    }
    /** The case this body would carry out now, or null: an open case against someone in sight that it is willing and fit to carry out. Reads only. */
    private Case candidate() {
        if (!enabled() || !(entity.level() instanceof ServerLevel level) || !entity.family().adult()) return null;
        var open = CASES.get(level);
        if (open != null) for (var c : open.values()) {
            if (c.target().equals(servedTarget) && c.since() == servedSince) continue;
            if (!(level.getEntity(c.target()) instanceof YukkuriEntity accused) || !eligibleTarget(accused) || entity.distanceToSqr(accused) > 100
                    || lapsed(level, accused, c) || executorsOf(accused) >= MAX_EXECUTORS || !executor(entity, accused, c.reason())
                    || c.reason().equals("hatless") && entity.cannibalism().wouldHuntOverScorn(accused)
                    || !Senses.sees(entity, accused)) continue;
            return c;
        }
        return noticedCase(level);
    }
    /** The frenzied peer this body noticed a moment ago, as the case it would open against it. Reads only. */
    private Case noticedCase(ServerLevel level) {
        if (noticed == null || level.getGameTime() - noticedAt > NOTICE_TICKS || !(level.getEntity(noticed) instanceof YukkuriEntity peer)
                || !eligibleTarget(peer) || !peer.mind().nonYukkuri() || peer.mind().course() != MindLife.Course.FRENZY
                || entity.distanceToSqr(peer) > 100 || executorsOf(peer) >= MAX_EXECUTORS || !executor(entity, peer, "non_yukkuri")
                || !Senses.sees(entity, peer) || Respite.get(level).until.getOrDefault(peer.getUUID(), 0L) > level.getGameTime()) return null;
        return new Case(peer.getUUID(), "non_yukkuri", entity.getUUID(), level.getGameTime(), false);
    }
    private boolean valid() {
        return target != null && target.isAlive() && !target.isRemoved() && target.level() == entity.level()
                && Participation.can(entity, Participation.Kind.DUTY, true)
                && !entity.body().weak() && !BodyAbility.frail(entity)
                && !target.isPassenger() && !target.coldStiff()
                && !entity.fleeing() && entity.body().healthRatio() >= .3f
                && entity.distanceToSqr(target) < CHASE_RANGE * CHASE_RANGE && ticks < GIVE_UP_TICKS && eligibleTarget(target)
                && !(hatlessReason() && Recognition.junkCovered(target))
                && !(reason.equals("hatless") && SettlementSociety.sparesHatlessBlame(entity, target)) && enabled();
    }
    /** The clock's look for the non-yukkuri frenzy of a peer: it only remembers it; opening the case is the body's own begin (the hatless and the monstrous are noticed by Contempt). */
    public void notice() {
        if (target != null || !enabled() || --scanWait > 0 || !(entity.level() instanceof ServerLevel level)) return;
        scanWait = 200 + entity.getRandom().nextInt(100);
        if (!entity.family().adult() || entity.inert()) return;
        for (var peer : level.getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8),
                p -> p != entity && eligibleTarget(p) && Senses.sees(entity, p) && p.mind().nonYukkuri()
                        && p.mind().course() == MindLife.Course.FRENZY)) {
            if (!executor(entity, peer, "non_yukkuri") || entity.getRandom().nextInt(3) != 0) continue;
            noticed = peer.getUUID(); noticedAt = level.getGameTime(); return;
        }
    }
    public DriveGoal goal() { return goal; }
    private final class Executor extends DriveGoal {
        Executor() { super(entity); setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP)); }
        @Override protected boolean eligible() { return enabled() && !entity.inert(); }
        @Override protected List<Desire> wants() {
            var running = target;
            var c = running != null ? null : candidate();
            if (c == null && running == null) return List.of();
            var accused = running != null ? running.getUUID() : c.target();
            String why = running != null ? reason : c.reason();
            return List.of(Desire.offer("sanction", "carry_out", accused, DriveWeights.of("sanction", "carry_out", 70), 0, Tier.URGENT,
                    () -> why, () -> "case against " + accused + " for " + why));
        }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            var c = candidate();
            if (c == null || !c.target().equals(offer.desire().target())) return false;
            if (!(((ServerLevel) entity.level()).getEntity(c.target()) instanceof YukkuriEntity accused)) return false;
            // A noticed frenzy has no live case yet (none, or only a lapsed one): carrying it out opens it, by this body's own decision.
            if (judged(accused) == null && !request(accused, c.reason(), entity)) return false;
            if (c.target().equals(noticed)) noticed = null;
            return take(c);
        }
        @Override public boolean stillValid() { return valid(); }
        @Override public ExecutorGate.Step advance() {
            if (!valid()) return ExecutorGate.Step.FAILED;
            step();
            return target == null ? ExecutorGate.Step.DONE : ExecutorGate.Step.RUNNING;
        }
        @Override public void end(String why) { halt(); }
    }
    private boolean hatlessReason() { return nakedGround(reason); }
    private void step() {
        if (!valid()) return;
        ticks++;
        var seen = closeIn.watch(target);
        if (mustSpareTarget()) { finish(false); return; }
        if (target.distanceToSqr(ground) >= CHASE_RANGE * CHASE_RANGE) {
            GameplayLog.event(entity, "sanction", "accused driven off target={} from={} at={}", target.getUUID(), GameplayLog.at(ground), GameplayLog.at(target.position()));
            finish(true);
            return;
        }
        if (!declared && seen != null && seen.perceived() && seen.distanceSqr(entity) <= 9) {
            declared = true; declareTicks = 30; closeIn.stop();
            String declareLine = reason.equals("monster") ? "hatless_monster" : hatlessReason() ? "hatless_sanction" : "settlement_drive";
            var declare = Facts.of(declareLine);
            if (Performances.play(entity, "anger.sanction_declare", declare))
                entity.beat("sanction_declare", declareLine);
            // The anger starts with the declaration and carries through the acts (a huff about the accused, below being scorned).
            entity.mind().feeling().begin(EmotionCourse.Kind.RAGE, .3f, target.getUUID(), entity.blockPosition());
            Provocation.puffAt(entity, target);
            return;
        }
        if (declareTicks > 0) { declareTicks--; return; }
        if (sanctionWindup.active()) {
            boolean isDrive = sanctionWindup.isDriveOff();
            var stage = sanctionWindup.tick(entity, target);
            if (stage != StrikeCheck.Windup.IMPACT) return;
            boolean lands = seen != null && StrikeCheck.landsAtImpact(closeIn.reaches(target), closeIn.inFront(target),
                    seen.perceived() && entity.hasLineOfSight(target));
            if (!lands) { closeIn.breathe(StrikeWindup.RECOVERY_TICKS); return; }
            closeIn.breathe(ACT_INTERVAL);
            act((ServerLevel) entity.level(), isDrive);
            return;
        }
        var chase = closeIn.tick(seen, declared ? 1.25 : 1.15);
        if (chase == CloseIn.Result.CLOSING) return;
        if (chase != CloseIn.Result.READY) { finish(false); return; }
        if (acts + 1 >= ACTS) {
            String line = hatlessReason() ? "hatless_sanction_drive" : "settlement_drive";
            if (sanctionWindup.prepare(entity, target) && Performances.play(entity, "anger.sanction_drive", Facts.of(line))) {
                sanctionWindup.commit(entity, target, true);
                entity.beat("sanction_drive", line);
            }
        } else if (sanctionWindup.prepare(entity, target) && Performances.play(entity, "anger.sanction_act", Facts.of(""))) {
            sanctionWindup.commit(entity, target, false);
        }
    }
    /** One act of bullying; the last one tries to drive the accused away. */
    private void act(ServerLevel level, boolean drive) {
        acts++;
        var relations = YukkuriWorldData.get(level);
        target.life().personality().relationshipChanged(entity.getUUID(), -5, 0);
        relations.relate(entity.getUUID(), target.getUUID(), -2);
        if (drive || acts >= ACTS) { driveOff(drive); return; }
        // What it shouts can call a defender out, who ends the case on the spot.
        if (target == null) return;
        String what;
        float healthBefore = target.getHealth();
        boolean transferred = false;
        boolean damageAccepted = false;
        if (!snatched && (target.life().hasMouthFood() || target.treasure().count() > 0 && !entity.treasure().full())) {
            snatched = true;
            boolean food = target.life().snatchedBy(entity);
            transferred = food || entity.treasure().snatchFrom(target);
            what = food ? "snatch_food" : transferred ? "snatch_treasure" : "snatch_failed";
        } else if (mayBite() && !hasDamaged(target)) {
            float before = target.getHealth();
            var outcome = target.hurtBiteWoundResult(level.damageSources().mobAttack(entity), BITE);
            if (target == null) return;
            var step = ShellLife.sanctionStep(outcome.accepted(), outcome.shell(), before - target.getHealth());
            damageAccepted = step == ShellLife.SanctionStep.BODY_BITE;
            if (step == ShellLife.SanctionStep.SHELL_PUSH) {
                recordDamage(target);
                what = "push";
            } else if (step == ShellLife.SanctionStep.BODY_BITE) {
                recordDamage(target);
                target.life().personality().bulliedBy(entity.life().personality());
                if (target.life().hasAccessory() && !target.headwear().isShell() && entity.getRandom().nextInt(3) == 0) target.headwear().harm(1, "sanction", false);
                what = "bite";
            } else {
                target.shellRetraction().shoved(entity, .55);
                target.knockback(.55, entity.getX() - target.getX(), entity.getZ() - target.getZ());
                target.hurtMarked = true;
                what = "push";
            }
        } else {
            target.shellRetraction().shoved(entity, .55);
            target.knockback(.55, entity.getX() - target.getX(), entity.getZ() - target.getZ());
            target.hurtMarked = true;
            what = "push";
        }
        if (target.isAlive()) target.mind().add(1, "bullied");
        GameplayLog.event(entity, "sanction", "act={} target={} reason={} step={}/{} health={} -> {} transferred={}",
                what, target.getUUID(), reason, acts, ACTS, healthBefore, target.getHealth(), transferred);
        // An accepted bite already decided through YukkuriDamage; record fear before handing pushes and real theft to respondToBullying.
        boolean handled = target.isAlive() && !damageAccepted && (transferred || what.equals("push"));
        if (handled) {
            target.life().personality().relationshipChanged(entity.getUUID(), 0, PunishmentReaction.PEER_FEAR_GAIN);
            target.respondToBullying(entity);
        }
        if (!what.equals("snatch_failed")) PunishmentReaction.peer(target, entity, what, what.equals("bite") || handled);
        if (!target.isAlive()) finish(false);
    }
    /** Biting stops once the accused is badly hurt: the sanction stays bullying. */
    private boolean mayBite() {
        return target.body().healthRatio() > HEALTH_FLOOR + BITE / Math.max(1, target.getMaxHealth()) && !target.body().weak() && !target.body().dying()
                && target.body().coreIntact();
    }
    /** Low-health or otherwise fragile targets end the case instead of being followed and pushed. */
    private boolean mustSpareTarget() {
        return target.body().healthRatio() <= HEALTH_FLOOR || target.body().weak() || target.body().dying() || !target.body().coreIntact();
    }
    private void driveOff(boolean played) {
        String line = hatlessReason() ? "hatless_sanction_drive" : "settlement_drive";
        if (!played && Performances.play(entity, "anger.sanction_drive", Facts.of(line)))
            entity.beat("sanction_drive", line);
        target.life().personality().relationshipChanged(entity.getUUID(), 0, PunishmentReaction.PEER_FEAR_GAIN);
        boolean resisted = target.respondToBullying(entity);
        target.mind().add(3, "drive_off_attempt");
        PunishmentReaction.peer(target, entity, "drive_off", true);
        GameplayLog.event(entity, "sanction", "drive off attempted target={} response={}", target.getUUID(), resisted ? "counterattack" : "flee");
        finish(!resisted);
    }
    /** Ends this body's part in the case, whoever asks (the cover answered the grounds, the accused escaped, a fight began). */
    public void halt() {
        sanctionWindup.cancel();
        if (target != null) finish(false);
        closeIn.stop();
        entity.getNavigation().stop();
    }
    /** {@code done}: the full round was carried out and the accused driven off. */
    private boolean finish(boolean done) {
        sanctionWindup.cancel();
        int performed = acts;
        var victim = target; String why = reason; target = null; declared = false; acts = 0;
        if (victim != null && entity.level() instanceof ServerLevel served) {
            var open = cases(served).get(victim.getUUID());
            servedTarget = victim.getUUID(); servedSince = open == null ? 0 : open.since();
        }
        if (victim == null) return false;
        if (entity.level() instanceof ServerLevel level) {
            // A case nobody got to act on stays open: this body does not take it up again (servedTarget), and it lapses by itself.
            boolean spared = !victim.isAlive() || victim.body().dying() || victim.body().weak()
                    || victim.body().healthRatio() <= HEALTH_FLOOR || !victim.body().coreIntact();
            boolean concluded = done || performed > 0 || spared;
            if (concluded && !(nakedGround(why) && Recognition.junkCovered(victim)) && executorsOf(victim) == 0) {
                cases(level).remove(victim.getUUID());
                Respite.get(level).grant(victim.getUUID(), level.getGameTime() + RESPITE_TICKS);
            }
            GameplayLog.event(entity, "sanction", "executor ended target={} reason={} roundComplete={} targetAlive={} targetDying={} targetHealth={} acts={}",
                    victim.getUUID(), why, done, victim.isAlive(), victim.body().dying(), victim.getHealth(), performed);
        }
        if (done && entity.isAlive()) Performances.play(entity, "anger.sanction_done", Facts.of(""));
        return false;
    }
}
