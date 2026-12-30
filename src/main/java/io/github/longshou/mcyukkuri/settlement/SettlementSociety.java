package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.headwear.Recognition;

import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.YukkuriStatus;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** Actual nearby witnesses create social consequences; a missing hat alone creates none. */
public final class SettlementSociety {
    /** The same observer rejects the same member again only after a longer gap: one rejection per encounter. */
    private static final long REJECT_GAP = 200, ENCOUNTER_GAP = 1200;
    private final YukkuriEntity entity;
    public SettlementSociety(YukkuriEntity entity) { this.entity = entity; }
    private ServerLevel level() { return (ServerLevel)entity.level(); }
    public SettlementData.Role role() {
        return entity.level().isClientSide ? SettlementData.Role.FREE
                : SettlementData.get(level()).role(entity.settlement().group(), entity.getUUID());
    }
    /** Stands in the group as an 嗯嗯奴隶 (settlement/PitSlave owns what that life is). */
    public boolean slave() { return role() == SettlementData.Role.UNUN_SLAVE; }
    /** Current pit slave: only its own pit/social pressures are bounded. */
    public boolean pitPressureProtected() {
        var record = record();
        return record != null && record.role == SettlementData.Role.UNUN_SLAVE;
    }
    public SettlementData.Member record() {
        if (entity.level().isClientSide) return null;
        var group = entity.settlement().group();
        return group == null ? null : SettlementData.get(level()).member(group, entity.getUUID());
    }
    public static boolean sameGroup(YukkuriEntity first, YukkuriEntity second) {
        var group = first.settlement().group();
        var other = second.settlement().group();
        return first != second && first.level() == second.level() && group != null && other != null && group.id.equals(other.id);
    }
    /** The group's own 嗯嗯奴隶: never beaten for being hatless. */
    public static boolean sparesHatlessBlame(YukkuriEntity observer, YukkuriEntity target) {
        return sameGroup(observer, target) && target.settlement().society().slave();
    }
    /** A roaming band's own members travel together and know each other: same group, and that group is a band
     *  (user 12-13 WT-32 candidate C). Outsiders still go by the hat alone. */
    public static boolean sameBand(YukkuriEntity first, YukkuriEntity second) {
        var group = first.settlement().group();
        return group != null && group.kind == SettlementData.Kind.BANDITS && sameGroup(first, second);
    }
    public static boolean accepted(YukkuriEntity member) {
        var role = member.settlement().society().role();
        return role == SettlementData.Role.MEMBER || role == SettlementData.Role.LEADER;
    }
    /** A friendly answer from an actual resident can welcome a familiar stray or a cured former resident. */
    public void welcome(YukkuriEntity guest) {
        if (!canWelcome(guest)) return;
        var before = guest.status().identity();
        guest.settlement().join(entity.settlement().group());
        guest.pet().leaveTownLife();
        Performances.play(guest, "joy.settlement_peer", Facts.of("settlement_welcome"));
        guest.moldExile().welcomed(entity);
        YukkuriStatus.identityChanged(guest, before, "settlement_welcome");
    }

    public boolean canWelcome(YukkuriEntity guest) {
        var guestIdentity = guest.status().identity();
        boolean youngSeeking = guest.family().seekingFamilyHelp();
        boolean eligible = guestIdentity == Identity.STRAY || guestIdentity == Identity.WILD_FAMILY && youngSeeking
                || guest.moldExile().eligibleForWelcome(entity);
        if (!eligible || guest.body().mold() > 0 || !(guest.family().adult() || youngSeeking)
                || entity.status().identity() != Identity.WILD_SETTLEMENT || !accepted(entity)) return false;
        var group = entity.settlement().group();
        if (group == null || group.kind != SettlementData.Kind.FOREST || !entity.life().canRecognize(guest)
                || !guest.life().canRecognize(entity)
                || guest.blockPosition().distSqr(group.center) > CommunityRules.TERRITORY * CommunityRules.TERRITORY) return false;
        var relations = YukkuriWorldData.get(level());
        return relations.affinity(entity.getUUID(), guest.getUUID()) >= BondLevels.AFFINITY_ACQUAINTED
                && relations.affinity(guest.getUUID(), entity.getUUID()) >= BondLevels.AFFINITY_NEUTRAL;
    }
    private static boolean available(YukkuriEntity member) {
        return member.isAlive() && !member.inert() && !member.isPanicking() && !member.isCommandPlaying()
                && !member.operations().active() && !member.life().isSleeping() && !member.life().hasUrgentNeed()
                && member.life().mealTicks() == 0 && !member.family().active() && !member.isPassenger();
    }
    /** Recognition past a missing hat is the observer's intellect (headwear.Recognition). */
    public static boolean rejects(YukkuriEntity observer, YukkuriEntity target) {
        return sameGroup(observer, target) && accepted(observer) && observer.life().personality().temperament().is(Gate.HARSH)
                && Recognition.unrecognizedHatless(observer, target);
    }
    public static boolean avoids(YukkuriEntity observer, YukkuriEntity target) {
        if (MoldExile.avoids(observer, target) || observer.headwear().avoidsTaunter(target)) return true;
        if (!sameGroup(observer, target)) return false;
        if (rejects(observer, target)) return true;
        var record = target.settlement().society().record();
        return record != null && observer.getUUID().equals(record.observer)
                && record.rememberedUntil > observer.level().getGameTime();
    }
    public void tick() {
        if (entity.tickCount % 100 != 0 || !entity.isAlive()) return;
        var group = entity.settlement().group();
        if (group == null) return;
        // The target need not be free to act: nearby witnesses can reject a hatless member even while it eats, sleeps or panics.
        if (available(entity)) LeaderSuccession.observe(entity, group);
        var data = SettlementData.get(level());
        var record = data.member(group, entity.getUUID());
        long now = level().getGameTime();
        // Handles the original accessory being returned while transported to another dimension.
        if ((entity.life().hasAccessory() || entity.life().accessoryCustodied()) && record.rejections > 0) { restored("accessory"); return; }
        if (now < record.nextObservation) return;
        var box = entity.getBoundingBox().inflate(6);
        // A slave already lives at the bottom of the pit: the harsh witnesses below are what put a member there, and the pit is
        // not another hatless encounter for it.
        if (record.role == SettlementData.Role.UNUN_SLAVE) return;
        var observers = LoadedGroupMembers.query(level(), group.id, box,
                peer -> available(peer) && rejects(peer, entity) && Senses.sight(peer, entity, null) == Sight.Line.CLEAR
                        && !(peer.getUUID().equals(record.observer) && now - (record.nextObservation - REJECT_GAP) < ENCOUNTER_GAP));
        var observer = LoadedGroupMembers.minimum(level(), box, observers, entity::distanceToSqr);
        if (observer == null) return;
        record.nextObservation = now + REJECT_GAP; record.observer = observer.getUUID();
        int before = record.rejections;
        record.rejections = Math.min(5, before + 1);
        if (before < 5) {
            YukkuriWorldData.get(level()).relate(observer.getUUID(), entity.getUUID(), -2);
            entity.life().personality().decided("settlement_rejected");
            GameplayLog.event(entity, "settlement", "hatless rejected rejections={} observer={} role={}", record.rejections,
                    observer.getUUID(), record.role);
        }
        if (record.rejections >= 2 && accepted(entity)) record.role = SettlementData.Role.SHUNNED;
        if (record.rejections >= 5 && record.role == SettlementData.Role.SHUNNED) {
            var beforeIdentity = entity.status().identity();
            // These thresholds are project design. Attachment alone is never equated with obedience.
            boolean docile = entity.family().adult() && entity.life().personality().temperament().is(Gate.DOCILE);
            // A colony keeps one 嗯嗯奴隶 (project design, feedback 4): its place in the pit is single, the next one is driven off.
            boolean taken = data.hasSlave(group, entity.getUUID());
            // The pit feeds it only as well as the grown members stock it: with fewer than two others it would starve.
            int adults = LoadedGroupMembers.query(level(), group.id, new AABB(group.center).inflate(64),
                    peer -> peer.isAlive() && peer.family().adult()).size();
            boolean kept = SettlementComposition.canKeepPitSlave(adults);
            record.role = docile && !taken && kept ? SettlementData.Role.UNUN_SLAVE : SettlementData.Role.OUTCAST;
            YukkuriStatus.identityChanged(entity, beforeIdentity, "settlement_outcast");
            if (before < 5) {
                CommunityRules.hatlessOutcome(entity, group, record.role);
                GameplayLog.event(entity, "settlement", "hatless outcome role={} rejections={} observer={} docile={} adults={} slave_place_taken={}",
                        record.role, record.rejections, observer.getUUID(), docile, adults, taken);
            }
        }
        String event = record.role == SettlementData.Role.OUTCAST ? "settlement_drive"
                : record.role == SettlementData.Role.UNUN_SLAVE ? "settlement_assign" : "settlement_shun";
        if (record.role == SettlementData.Role.UNUN_SLAVE) orderedBy(observer);
        observer.getLookControl().setLookAt(entity, 25, 25);
        Performances.play(observer, "anger.role_drive", Facts.of(event));
        if (record.role == SettlementData.Role.UNUN_SLAVE) entity.mind().feltSlavePressure(EmotionEvent.SUBMITTED);
        else entity.mind().felt(EmotionEvent.SOCIAL_HURT);
        Performances.play(entity, "sad.settlement_hurt", Facts.of(record.role == SettlementData.Role.UNUN_SLAVE ? "settlement_submit" : "settlement_hurt"));
        // The rejected one withdraws from the one who turned on it (a slave is sent to the pit instead).
        if (record.role != SettlementData.Role.UNUN_SLAVE) entity.frightenFrom(observer);
        data.setDirty();
    }
    /** This slave cleans round that member's home for a while: a bounded order by a real member, never remote group omniscience. */
    private void orderedBy(YukkuriEntity member) {
        var data = SettlementData.get(level());
        data.assign(entity.settlement().group(), record(), member.getUUID(), level().getGameTime() + 1200);
        data.setDirty();
        GameplayLog.event(entity, "settlement", "cleanup ordered by={}", member.getUUID());
    }
    /** After a member's own mockery of a slave kept in the pit: one per slave per 400 ticks. Transient. */
    private static final Map<YukkuriEntity, Long> MOCKED = new WeakHashMap<>();

    /**
     * A member has just let go at the pit bank. Any 嗯嗯奴隶 of the group in sight of it is jeered at by the harsh members who can
     * see it (up to three, including this one): their angry reaction and a small, real drop of their regard for it; the slave
     * feels submitted and is splashed (hygiene). Project design; one witness gives a short order (pit_order) and the slave goes cleaning on it, the
     * rest only show faces.
     */
    /** Clear line to the slave itself, or to the air right above it when looking down into a pit whose lip clips an eye-to-eye ray. */
    private static boolean seesSlaveAtPit(YukkuriEntity viewer, YukkuriEntity slave) {
        return Senses.sight(viewer, slave, null) == Sight.Line.CLEAR
                || slave.getY() + 0.5 < viewer.getY()
                && Senses.sees(viewer, Vec3.atCenterOf(slave.blockPosition().above()), (BlockPos) null, null);
    }

    public void pitExcreted() {
        var group = entity.settlement().group();
        if (group == null || !accepted(entity)) return;
        long now = level().getGameTime();
        for (var slave : LoadedGroupMembers.query(level(), group.id, entity.getBoundingBox().inflate(7),
                peer -> peer.isAlive() && peer.settlement().society().role() == SettlementData.Role.UNUN_SLAVE
                        && seesSlaveAtPit(entity, peer))) {
            var last = MOCKED.get(slave);
            if (last != null && now - last < 400) continue;
            MOCKED.put(slave, now);
            var witnesses = new ArrayList<>(LoadedGroupMembers.query(level(), group.id, slave.getBoundingBox().inflate(6),
                    peer -> peer != slave && peer.isAlive() && !peer.inert() && !peer.life().isSleeping()
                            && accepted(peer) && peer.life().personality().temperament().is(Gate.HARSH)
                            && seesSlaveAtPit(peer, slave)));
            if (witnesses.size() > 3) witnesses.subList(3, witnesses.size()).clear();
            boolean ordered = false;
            for (var witness : witnesses) {
                witness.getLookControl().setLookAt(slave, 25, 25);
                // The assignment speech was made once, when the slave was appointed; each excretion gets one short order from one witness.
                if (!ordered) {
                    ordered = Performances.play(witness, "anger.pit_order", Facts.of("pit_order").to(slave).whenSpoken(said -> {
                        var line = NativeDialogue.byKey(witness.getDialogueKey());
                        if (said && line != null && line.events().contains("pit_order")
                                && witness.isAlive() && sameGroup(slave, witness) && accepted(witness)
                                && slave.settlement().society().slave()
                                && Senses.perceives(slave, witness.getEyePosition(), null, Cue.COMPANION_CALL) != null) {
                            slave.settlement().society().orderedBy(witness);
                            slave.speakResolved("pit_slave_submit", 2, ignored -> {});
                        }
                    }));
                } else Performances.play(witness, "anger.pit_order", Facts.of(""));
                YukkuriWorldData.get(level()).relate(witness.getUUID(), slave.getUUID(), -1);
            }
            float before = slave.life().hygiene();
            slave.life().changeHygiene(-3);
            slave.mind().feltSlavePressure(EmotionEvent.SUBMITTED);
            Performances.play(slave, "sad.pit_mockery", Facts.of(ordered ? "" : "pit_slave_submit"));
            GameplayLog.event(slave, "settlement", "pit mockery witnesses={} excretor={} hygiene={} -> {}", witnesses.size(), entity.getUUID(),
                    before, slave.life().hygiene());
        }
    }

    public void restored(String cause) {
        var group = entity.settlement().group();
        if (group == null) return;
        var record = record();
        if (record.rejections == 0) return;
        var beforeIdentity = entity.status().identity();
        boolean wasSlave = record.role == SettlementData.Role.UNUN_SLAVE;
        long now = level().getGameTime();
        SettlementData.get(level()).restore(group, entity.getUUID(), now);
        if (wasSlave && record.role != SettlementData.Role.UNUN_SLAVE) entity.settlement().freedFromPit(now);
        YukkuriStatus.identityChanged(entity, beforeIdentity, "settlement_restored");
        entity.settlement().duties().cancelAssignment();
        entity.life().personality().decided("settlement_restored");
        GameplayLog.event(entity, "settlement", "hatless outcome role={} cause={}", role(), cause);
        // No affinity reset: the actual prior interactions remain in YukkuriWorldData.
    }
    public boolean dejected() {
        var role = role();
        return role == SettlementData.Role.SHUNNED || role == SettlementData.Role.OUTCAST || role == SettlementData.Role.UNUN_SLAVE;
    }
}
