package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.GriefVow.Lost;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import io.github.longshou.mcyukkuri.status.YukkuriStatus;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

/** Server queries only. Recognition, distance and willingness remain the caller's responsibility. */
public final class Bonds {
    /** BIO includes incident ancestry; CARE is the ledger's care parents and siblings.
     * MATE accepts either recorded direction; HOUSEHOLD means the same registered FAMILY group. */
    public enum Kin { BIO, CARE, MATE, HOUSEHOLD, GROUP }

    public static boolean kin(YukkuriEntity a, YukkuriEntity b, Set<Kin> kinds) {
        for (Kin kind : kinds) {
            boolean matches = switch (kind) {
                case BIO -> biological(a, b);
                case CARE -> careKin(a, b);
                case MATE -> eitherMate(a, b);
                case HOUSEHOLD -> sameHousehold(a, b);
                case GROUP -> sameGroupId(a, b);
            };
            if (matches) return true;
        }
        return false;
    }
    public static boolean biological(YukkuriEntity a, YukkuriEntity b) {
        return FamilyData.get((ServerLevel) a.level()).related(a.getUUID(), b.getUUID());
    }
    public static boolean careKin(YukkuriEntity a, YukkuriEntity b) {
        return FamilyData.get((ServerLevel) a.level()).socialKin(a.getUUID(), b.getUUID());
    }
    /** One direction deliberately differs from eitherMate and mutualMates. */
    public static boolean recordedMate(YukkuriEntity a, YukkuriEntity b) {
        return b.getUUID().equals(a.family().partner());
    }
    public static boolean eitherMate(YukkuriEntity a, YukkuriEntity b) {
        return recordedMate(a, b) || recordedMate(b, a);
    }
    public static boolean mutualMates(YukkuriEntity a, YukkuriEntity b) {
        return recordedMate(a, b) && recordedMate(b, a);
    }
    /**
     * The one severance operation every path ends in (driven out, mould exile, a search given up). The cut is mutual and permanent: the
     * ledger keeps the relation but marks it severed ({@link FamilyData#severed}), so the parent no longer counts the child and the child
     * no longer expects the parent; the child leaves the family household it was in, and a free wild child becomes a stray. {@code reason}
     * is only logged. {@code parent} may be null when she is unloaded or dead.
     */
    public static void sever(ServerLevel level, UUID parentId, YukkuriEntity parent, YukkuriEntity child, String reason) {
        var data = FamilyData.get(level);
        if (parent != null) data.dismissChild(parent, child.getUUID(), reason);
        else data.dismissChild(level, parentId, child.getUUID(), reason);
        var household = child.settlement().recordedGroup();
        if (household != null && household.kind == SettlementData.Kind.FAMILY) child.settlement().exile();
        var before = child.status().identity();
        if (!before.wild()) return;
        child.pet().markTownRoots();
        YukkuriStatus.identityChanged(child, before, "severed");
    }
    /** Recorded entity parents, without the ledger's sibling or incident-source expansion; a child she is driving out is no longer hers. */
    public static boolean parentOf(YukkuriEntity parent, YukkuriEntity child) {
        return (parent.getUUID().equals(child.family().mother()) || parent.getUUID().equals(child.family().father()))
                && FamilyData.get((ServerLevel)parent.level()).acknowledgesChild(parent.getUUID(),child.getUUID())
                && !parent.getUUID().equals(child.drivenOut().driver());
    }
    public static boolean directParentChild(YukkuriEntity a, YukkuriEntity b) {
        return parentOf(a, b) || parentOf(b, a);
    }
    /** Siblings sharing a non-severed parent; never a direct parent/child or driven-out tie. */
    public static boolean sibling(YukkuriEntity a, YukkuriEntity b) {
        boolean drivenOut = a.getUUID().equals(b.drivenOut().driver()) || b.getUUID().equals(a.drivenOut().driver());
        return !drivenOut && FamilyData.get((ServerLevel) a.level()).siblingOf(a.getUUID(), b.getUUID());
    }
    /** FamilyLife.caresFor includes adulthood/childhood gates; CARE does not. */
    public static boolean currentCarePair(YukkuriEntity a, YukkuriEntity b) {
        return a.family().caresFor(b) || b.family().caresFor(a);
    }
    public static boolean careOrMate(YukkuriEntity a, YukkuriEntity b) {
        return careKin(a, b) || eitherMate(a, b);
    }
    public static boolean comfortFamily(YukkuriEntity a, YukkuriEntity b) {
        return mutualMates(a, b) || directParentChild(a, b);
    }
    public static boolean sameGroupId(YukkuriEntity a, YukkuriEntity b) {
        UUID group = a.settlement().groupId();
        return group != null && group.equals(b.settlement().groupId());
    }
    public static boolean sameHousehold(YukkuriEntity a, YukkuriEntity b) {
        var group = a.settlement().group();
        return group != null && group.kind == SettlementData.Kind.FAMILY && sameGroupId(a, b);
    }
    /** The remains' own mate, recorded on either side and read from the corpse when that body is absent. */
    public static boolean corpseMate(YukkuriEntity observer, UUID dead, UUID deadPartner) {
        return dead != null && (dead.equals(observer.family().partner()) || observer.getUUID().equals(deadPartner));
    }
    /** The corpse's partner copy is authoritative even when the other entity is absent. */
    public static boolean corpseKin(YukkuriEntity observer, UUID dead, UUID deadPartner) {
        var data = FamilyData.get((ServerLevel) observer.level());
        return corpseMate(observer, dead, deadPartner) || data.socialKin(observer.getUUID(), dead)
                || data.related(observer.getUUID(), dead);
    }
    /** How the dead one related to {@code observer}: mate (the corpse's partner copy counts), own child, mother, father, or anyone else. */
    public static Lost lostRelation(YukkuriEntity observer, UUID lost, UUID lostPartner) {
        var family = observer.family();
        if (corpseMate(observer, lost, lostPartner)) return Lost.PARTNER;
        if (FamilyData.get((ServerLevel) observer.level()).children(observer.getUUID()).contains(lost)) return Lost.CHILD;
        if (lost.equals(family.mother())) return Lost.MOTHER;
        if (lost.equals(family.father())) return Lost.FATHER;
        return Lost.OTHER;
    }
    /**
     * Pure closeness math (no Minecraft types, unit-tested). Combines the relational tie (partner/child 1, parent .9, other kin .45,
     * modulated by affinity from -20..30; non-kin acquaintance up to .50 over affinity 0..60) with the observer's empathy baseline
     * (friendliness and attachment, 0.10..1.0). One authority shared by grief courses, death unease, guard drive and stench tolerance.
     */
    public static final class Closeness {
        private Closeness() {}

        public static float bondStrength(Lost relation, boolean otherKin, int affinity) {
            float relBase = switch (relation) {
                case PARTNER, CHILD -> 1f;
                case MOTHER, FATHER -> .9f;
                case OTHER -> otherKin ? .45f : 0f;
            };
            if (relBase > 0) {
                float affMod = .10f + .60f * ramp(affinity, -20, 0) + .30f * ramp(affinity, 0, 30);
                return relBase * affMod;
            }
            return affinity > 0 ? .50f * ramp(affinity, 0, 60) : 0f;
        }

        public static float empathy(int friendliness, int attachment) {
            return Math.min(1f, .10f + .62f * ramp(friendliness, 10, 65) + .42f * ramp(attachment, 15, 70));
        }

        public static float of(Lost relation, boolean otherKin, int affinity, int friendliness, int attachment) {
            return Math.clamp(bondStrength(relation, otherKin, affinity) * empathy(friendliness, attachment), 0f, 1f);
        }

        private static float ramp(float value, float low, float high) {
            return Math.clamp((value - low) / (high - low), 0f, 1f);
        }
    }

    /** Relational bond strength (0-1) without multiplying empathy a second time (used by {@link io.github.longshou.mcyukkuri.mind.UneaseLevels#emotionalBlow}). */
    public static float bondStrength(YukkuriEntity observer, UUID lost, UUID lostPartner) {
        if (lost == null) return .9f;
        if (lostPartner == null && observer.level() instanceof ServerLevel server) {
            var person = FamilyData.get(server).person(lost);
            if (person != null) lostPartner = person.partner();
        }
        Lost relation = lostRelation(observer, lost, lostPartner);
        boolean otherKin = false;
        if (relation == Lost.OTHER) {
            otherKin = corpseKin(observer, lost, lostPartner);
            if (!otherKin) {
                var data = FamilyData.get((ServerLevel) observer.level());
                var me = data.person(observer.getUUID());
                var them = data.person(lost);
                otherKin = me != null && me.foster() != null && lost.equals(me.foster().parent())
                        || them != null && them.foster() != null && observer.getUUID().equals(them.foster().parent());
            }
        }
        int affinity = YukkuriWorldData.get((ServerLevel) observer.level()).affinity(observer.getUUID(), lost);
        return Closeness.bondStrength(relation, otherKin, affinity);
    }

    /**
     * How close the lost one was, 0-1: relational bond scaled by affinity and the observer's empathy ({@link Closeness}).
     * A null {@code lost} (unborn stem / unknown) stays .9. Shared by mind/EmotionCourse, mind/MindLife (deathMag),
     * social/CannibalDrive (bondBonus) and body/RemainsRot (stench tolerance).
     */
    public static float closeness(YukkuriEntity observer, UUID lost, UUID lostPartner) {
        if (lost == null) return .9f;
        Lost relation = lostRelation(observer, lost, lostPartner);
        boolean otherKin = false;
        if (relation == Lost.OTHER) {
            otherKin = corpseKin(observer, lost, lostPartner);
            if (!otherKin) {
                var data = FamilyData.get((ServerLevel) observer.level());
                var me = data.person(observer.getUUID());
                var them = data.person(lost);
                otherKin = me != null && me.foster() != null && lost.equals(me.foster().parent())
                        || them != null && them.foster() != null && observer.getUUID().equals(them.foster().parent());
            }
        }
        int affinity = YukkuriWorldData.get((ServerLevel) observer.level()).affinity(observer.getUUID(), lost);
        var p = observer.life().personality();
        return Closeness.of(relation, otherKin, affinity, p.friendliness(), p.attachment());
    }
    /** {@link #closeness} for a body on the ground: 0 for one that is neither kin nor ever liked (a stranger's corpse binds nobody). */
    public static float corpseCloseness(YukkuriEntity observer, UUID dead, UUID deadPartner) {
        boolean liked = YukkuriWorldData.get((ServerLevel) observer.level()).affinity(observer.getUUID(), dead) > 0;
        return liked || corpseKin(observer, dead, deadPartner) ? closeness(observer, dead, deadPartner) : 0;
    }
    public static boolean trustedPlayer(YukkuriEntity y, UUID player) {
        var p = y.life().personality();
        return p.trust(player) >= BondLevels.TRUST_FAMILIAR && p.fear(player) < BondLevels.AFFECTION_FEAR_LIMIT;
    }
    private Bonds() {}
}
