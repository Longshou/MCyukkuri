package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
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
import io.github.longshou.mcyukkuri.mind.MindLife;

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
public final class Sanction extends Goal {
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
    private int ticks, actWait, declareTicks, scanWait, acts;
    private boolean declared, snatched;

    public Sanction(YukkuriEntity entity) {
        this.entity = entity; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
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
        int taken = executorsOf(target);
        if (accuser != null && taken < MAX_EXECUTORS && executor(accuser, target, reason) && accuser.sanction().take(target, reason)) taken++;
        for (var other : level.getEntitiesOfClass(YukkuriEntity.class, target.getBoundingBox().inflate(10),
                e -> e != target && e != accuser && executor(e, target, reason) && e.hasLineOfSight(target)).stream()
                .sorted(Comparator.comparingInt((YukkuriEntity e) -> e.life().personality().friendliness())).toList()) {
            if (taken >= MAX_EXECUTORS) break;
            if (other.sanction().take(target, reason)) taken++;
        }
        if (taken == 0) return false;
        if (!cases(level).containsKey(target.getUUID())) {
            cases(level).put(target.getUUID(), new Case(target.getUUID(), reason, accuser == null ? null : accuser.getUUID(), level.getGameTime(), false));
            GameplayLog.event(target, "sanction", "case opened reason={} executors={} accuser={}", reason, taken, accuser == null ? null : accuser.getUUID());
        }
        return true;
    }
    /** The open case against this individual, or null. */
    public static Case judged(YukkuriEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return null;
        var c = cases(level).get(target.getUUID());
        // A case nobody carries out any more lapses (executors gave up or the accused escaped).
        if (c != null && level.getGameTime() - c.since() > GIVE_UP_TICKS + 200 && executorsOf(target) == 0) { cases(level).remove(target.getUUID()); return null; }
        return c;
    }
    private static boolean nakedGround(String reason) { return reason.equals("hatless") || reason.equals("monster"); }

    /** Close the live case and stop only executors whose grounds the cover answers. */
    public static void covered(YukkuriEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return;
        var open = cases(level).get(target.getUUID());
        if (open != null && nakedGround(open.reason())) cases(level).remove(target.getUUID());
        for (var observer : level.getEntitiesOfClass(YukkuriEntity.class, target.getBoundingBox().inflate(CHASE_RANGE),
                e -> e.sanction().target == target && e.sanction().hatlessReason())) observer.sanction().stop();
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
        if (e == target || !e.isAlive() || e.inert() || !e.family().adult() || !YukkuriStatus.identity(e).free() || e.profile().dangerToYukkuri()
                || e.profile().houseBody() || e.isPanicking() || e.life().isSleeping() || e.body().dying() || e.body().weak()
                || e.operations().active() || e.mind().nonYukkuri() || e.isPassenger() || e.body().healthRatio() < .6f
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
    boolean take(YukkuriEntity accused, String why) {
        if (target == accused) return true;
        if (target != null) return false;
        if (why.equals("hatless") && entity.cannibalism().chooseHuntOverScorn(accused)) return false;
        target = accused; reason = why; ticks = 0; actWait = 0; acts = 0; declared = false; declareTicks = 0; snatched = false;
        entity.social().stop(); entity.dailyLife().stop(); entity.groupInteraction().stop(); entity.playLife().stop();
        return true;
    }
    private boolean valid() {
        return target != null && target.isAlive() && !target.isRemoved() && target.level() == entity.level() && entity.isAlive()
                && !entity.fleeing() && !entity.body().dying() && entity.body().healthRatio() >= .3f
                && entity.distanceToSqr(target) < CHASE_RANGE * CHASE_RANGE && ticks < GIVE_UP_TICKS && eligibleTarget(target)
                && !(hatlessReason() && Recognition.junkCovered(target))
                && !(reason.equals("hatless") && SettlementSociety.sparesHatlessBlame(entity, target)) && enabled();
    }
    @Override public boolean canUse() {
        if (target != null) return valid() || finish(false);
        if (!enabled() || --scanWait > 0 || !(entity.level() instanceof ServerLevel level)) return false;
        scanWait = 200 + entity.getRandom().nextInt(100);
        if (!entity.family().adult() || entity.inert()) return false;
        // The hatless and the monstrous are noticed by Contempt; this scan only looks for the non-yukkuri frenzy.
        for (var peer : level.getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8),
                p -> p != entity && eligibleTarget(p) && entity.hasLineOfSight(p) && p.mind().nonYukkuri()
                        && p.mind().course() == MindLife.Course.FRENZY)) {
            if (!executor(entity, peer, "non_yukkuri") || entity.getRandom().nextInt(3) != 0) continue;
            if (request(peer, "non_yukkuri", entity)) return target != null;
        }
        return false;
    }
    @Override public boolean canContinueToUse() { return valid(); }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    private boolean hatlessReason() { return nakedGround(reason); }
    @Override public void tick() {
        if (!valid()) return;
        ticks++;
        entity.getLookControl().setLookAt(target, 30, 30);
        if (mustSpareTarget()) { finish(false); return; }
        double reach = (entity.getBbWidth() + target.getBbWidth()) * .5 + .45;
        double distance = entity.distanceToSqr(target);
        if (!declared) {
            if (distance > 9 || !entity.hasLineOfSight(target)) { if (ticks % 10 == 1) entity.life().navigate(target.blockPosition(), 1.15, false); return; }
            declared = true; declareTicks = 30; entity.getNavigation().stop();
            String declareLine = reason.equals("monster") ? "hatless_monster" : hatlessReason() ? "hatless_sanction" : "settlement_drive";
            var declare = Facts.of(declareLine);
            if (Performances.play(entity, "anger.sanction_declare", declare))
                entity.beat("sanction_declare", Performances.face("anger.sanction_declare", declare), declareLine);
            // The anger starts with the declaration and carries through the acts (a huff about the accused, below being scorned).
            entity.mind().feeling().begin(EmotionCourse.Kind.RAGE, .3f, target.getUUID(), entity.blockPosition());
            Provocation.puffAt(entity, target);
            return;
        }
        if (declareTicks > 0) { declareTicks--; entity.getNavigation().stop(); return; }
        if (distance > reach * reach || !entity.hasLineOfSight(target)) { if (ticks % 8 == 1) entity.life().navigate(target.blockPosition(), 1.25, false); return; }
        entity.getNavigation().stop();
        if (--actWait > 0) return;
        actWait = ACT_INTERVAL;
        act((ServerLevel) entity.level());
    }
    /** One act of bullying; the last one tries to drive the accused away. */
    private void act(ServerLevel level) {
        acts++;
        var relations = YukkuriWorldData.get(level);
        target.life().personality().relationshipChanged(entity.getUUID(), -5, 0);
        relations.relate(entity.getUUID(), target.getUUID(), -2);
        if (acts >= ACTS) { driveOff(); return; }
        Performances.play(entity, "anger.sanction_act", Facts.of(""));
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
            boolean accepted = target.hurtBiteWound(level.damageSources().mobAttack(entity), BITE);
            damageAccepted = accepted;
            if (accepted && target.getHealth() < before) {
                recordDamage(target);
                target.life().personality().bulliedBy(entity.life().personality());
                if (target.life().hasAccessory() && entity.getRandom().nextInt(3) == 0) target.headwear().harm(1, "sanction", false);
                what = "bite";
            } else {
                target.knockback(.55, entity.getX() - target.getX(), entity.getZ() - target.getZ());
                target.hurtMarked = true;
                what = "push";
            }
        } else {
            target.knockback(.55, entity.getX() - target.getX(), entity.getZ() - target.getZ());
            target.hurtMarked = true;
            what = "push";
        }
        if (target.isAlive()) target.mind().add(1, "bullied");
        GameplayLog.event(entity, "sanction", "act={} target={} reason={} step={}/{} health={} -> {} transferred={}",
                what, target.getUUID(), reason, acts, ACTS, healthBefore, target.getHealth(), transferred);
        // An accepted bite already decided through YukkuriDamage; pushes and real theft need the same handoff.
        if (target.isAlive() && !damageAccepted && (transferred || what.equals("push"))) target.respondToBullying(entity);
        if (!what.equals("snatch_failed")) PunishmentReaction.peer(target, entity, what, what.equals("bite"));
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
    private void driveOff() {
        String line = hatlessReason() ? "hatless_sanction_drive" : "settlement_drive";
        var drive = Facts.of(line);
        if (Performances.play(entity, "anger.sanction_drive", drive))
            entity.beat("sanction_drive", Performances.face("anger.sanction_drive", drive), line);
        boolean resisted = target.respondToBullying(entity);
        target.mind().add(3, "drive_off_attempt");
        PunishmentReaction.peer(target, entity, "drive_off", false);
        GameplayLog.event(entity, "sanction", "drive off attempted target={} response={}", target.getUUID(), resisted ? "counterattack" : "flee");
        finish(!resisted);
    }
    @Override public void stop() {
        if (target != null) finish(false);
        entity.getNavigation().stop();
    }
    /** {@code done}: the full round was carried out and the accused driven off. */
    private boolean finish(boolean done) {
        int performed = acts;
        var victim = target; String why = reason; target = null; declared = false; acts = 0;
        if (victim == null) return false;
        if (entity.level() instanceof ServerLevel level) {
            if (!(nakedGround(why) && Recognition.junkCovered(victim)) && executorsOf(victim) == 0) {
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
