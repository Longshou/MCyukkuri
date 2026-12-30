package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.PlacedTreasureEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Shared perception, ally counting, atomic ownership transfer, resource conservation,
 * sealing lessons, neighbor awareness, and eviction migration for burrow takeovers.
 */
public final class DenTakeover {
    public record Traces(boolean hasFood, boolean warmBed, boolean hasTreasures) {}

    private DenTakeover() {}

    public static boolean isScoundrel(YukkuriEntity body) {
        var p = body.life().personality();
        return EmptyNestBalance.isScoundrel(p.friendliness(), p.selfControl(), p.boldness());
    }

    /** Perceived living non-adult yukkuri inside the den (sight, cry, or sniffing close at the mouth). */
    public static List<YukkuriEntity> perceivedBabies(YukkuriEntity viewer, ShelterBlockEntity den) {
        if (!(viewer.level() instanceof ServerLevel level)) return List.of();
        var mouth = Vec3.atCenterOf(den.entrance());
        boolean sniffingMouth = den.holds(viewer) || viewer.distanceToSqr(mouth) <= 9;
        return level.getEntitiesOfClass(YukkuriEntity.class, den.interior().inflate(1),
                y -> y != viewer && y.isAlive() && !y.family().adult() && den.holds(y)
                        && (sniffingMouth
                                || Senses.sees(viewer, y)
                                || Senses.hears(viewer, y.getEyePosition(), null, Cue.LOST_CRY)));
    }

    /** Perceived living unrelated adult yukkuri inside or guarding {@code den} (sight, or scent/breath when sniffing at the mouth). */
    public static List<YukkuriEntity> perceivedAdults(YukkuriEntity viewer, ShelterBlockEntity den) {
        if (!(viewer.level() instanceof ServerLevel level)) return List.of();
        var mouth = Vec3.atCenterOf(den.entrance());
        boolean sniffingMouth = den.holds(viewer) || viewer.distanceToSqr(mouth) <= 9;
        return level.getEntitiesOfClass(YukkuriEntity.class, den.interior().inflate(3),
                y -> y != viewer && y.isAlive() && y.family().adult()
                        && !y.profile().dangerToYukkuri() && !y.profile().houseBody()
                        && !den.related(viewer.getUUID(), y.getUUID())
                        && (den.holds(y) || den.owns(y.getUUID()) && y.distanceToSqr(mouth) <= 25)
                        && (sniffingMouth && den.owns(y.getUUID()) && den.holds(y) || Senses.sees(viewer, y)));
    }

    /** True when any unrelated resident of {@code den} is physically lying inside it right now (even behind a wall or asleep). */
    public static boolean occupantsAtHome(ServerLevel level, ShelterBlockEntity den, UUID viewerId, boolean adultsOnly) {
        for (var id : den.residentIds()) {
            if (id.equals(viewerId) || den.related(viewerId, id)) continue;
            if (level.getEntity(id) instanceof YukkuriEntity r && r.isAlive() && den.holds(r)) {
                if (!adultsOnly || r.family().adult()) return true;
            }
        }
        return false;
    }

    /** True when {@code viewer} is near {@code den} and sees, hears, or smells strangers or a stranger-owned screen there. */
    public static boolean perceivesIntruder(YukkuriEntity viewer, ShelterBlockEntity den) {
        if (den == null || den.isRemoved()) return false;
        var mouth = Vec3.atCenterOf(den.entrance());
        if (viewer.distanceToSqr(mouth) > 100) return false;
        boolean seesScreen = DenBarrier.sealed(den) && Senses.sees(viewer, den.entrance(), null);
        boolean perceivesOccupants = !perceivedAdults(viewer, den).isEmpty()
                || perceivedBabies(viewer, den).stream().anyMatch(b -> !den.related(viewer.getUUID(), b.getUUID()));
        boolean insideWithStrangers = den.holds(viewer) && den.residentIds().stream()
                .anyMatch(id -> !id.equals(viewer.getUUID()) && !den.related(viewer.getUUID(), id));
        return EmptyNestBalance.perceivesTakeoverAtDen(seesScreen, perceivesOccupants, insideWithStrangers);
    }

    /** True when a displaced member near or seeing into {@code den} finds only its own kin/mates (no strangers or screen). */
    public static boolean perceivesOnlyOwnFamily(YukkuriEntity viewer, ShelterBlockEntity den) {
        if (den == null || den.isRemoved() || !(viewer.level() instanceof ServerLevel level)) return false;
        var mouth = Vec3.atCenterOf(den.entrance());
        boolean nearMouthOrInside = den.holds(viewer) || viewer.distanceToSqr(mouth) <= 9;
        boolean seesKin = viewer.distanceToSqr(mouth) <= 100 && den.residentIds().stream()
                .anyMatch(id -> !id.equals(viewer.getUUID()) && den.related(viewer.getUUID(), id)
                        && level.getEntity(id) instanceof YukkuriEntity r && r.isAlive() && Senses.sees(viewer, r));
        boolean allRelated = den.residentIds().stream().allMatch(id -> den.related(viewer.getUUID(), id));
        return EmptyNestBalance.reclaimOwnFamilyDen(
                nearMouthOrInside || seesKin,
                DenBarrier.sealed(den),
                !den.residentIds().isEmpty(),
                perceivesIntruder(viewer, den),
                allRelated);
    }

    /** Perceived extra adult allies backing {@code body} (same group, mate, or social kin within sight). */
    public static int countVisibleAllies(YukkuriEntity body, ShelterBlockEntity den) {
        if (!(body.level() instanceof ServerLevel level)) return 0;
        var groupId = body.settlement().groupId();
        var families = FamilyData.get(level);
        return level.getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(Sight.MAX_VIGILANT_RANGE),
                y -> y != body && y.isAlive() && y.family().adult()
                        && !y.profile().dangerToYukkuri() && !y.profile().houseBody()
                        && (groupId != null && groupId.equals(y.settlement().groupId())
                                || Bonds.eitherMate(body, y)
                                || families.socialKin(body.getUUID(), y.getUUID()))
                        && Senses.sees(body, y)).size();
    }

    /** Traces of absent owners visible or smelt from the mouth/interior. */
    public static Traces perceivedTraces(YukkuriEntity viewer, ShelterBlockEntity den) {
        if (!(viewer.level() instanceof ServerLevel level)) return new Traces(false, false, false);
        var pile = den.pile();
        boolean hasFood = pile != null && pile.food() > 0
                && (den.holds(viewer) || Senses.sees(viewer, pile.getBlockPos(), null));
        boolean warmBed = den.hasWarmBed();
        boolean hasTreasures = !level.getEntitiesOfClass(PlacedTreasureEntity.class, den.interior().inflate(1),
                t -> t.isAlive() && !t.item().isEmpty() && (den.holds(viewer) || Senses.sees(viewer, t))).isEmpty();
        return new Traces(hasFood, warmBed, hasTreasures);
    }

    /** Single-entry contest resolution called once by {@code ContestPrizes.denClaim}. */
    public static void resolveContest(ShelterBlockEntity den, YukkuriEntity winner, YukkuriEntity loser,
                                      YukkuriEntity challenger, boolean challengerIsScoundrel) {
        if (!(winner.level() instanceof ServerLevel level) || den.isRemoved()) return;
        long now = level.getGameTime();
        boolean winnerWasDefender = den.owns(winner.getUUID());
        boolean loserWasOwner = den.owns(loser.getUUID()) || den.getBlockPos().equals(loser.habitat().address());
        if (winnerWasDefender) {
            loser.habitat().avoidHome(den.getBlockPos(), EmptyNestBalance.EVICTED_AVOID_TICKS);
            if (loserWasOwner) {
                var excluded = new HashSet<UUID>();
                excluded.add(winner.getUUID());
                var loserHousehold = witnessedHousehold(level, den, loser, winner, false, excluded);
                finishLoserEviction(level, den, winner, loser, loserHousehold, now, false);
                GameplayLog.event(winner, "habitat", "den takeover outcome=reclaim_failed den={} winner={} loser={} scoundrel={}",
                        den.getBlockPos().toShortString(), winner.getUUID(), loser.getUUID(), challengerIsScoundrel);
            } else {
                GameplayLog.event(winner, "habitat", "den takeover outcome=evict_failed den={} winner={} loser={} scoundrel={}",
                        den.getBlockPos().toShortString(), winner.getUUID(), loser.getUUID(), challengerIsScoundrel);
            }
            return;
        }
        var loserExcluded = new HashSet<UUID>();
        loserExcluded.add(winner.getUUID());
        var loserHousehold = witnessedHousehold(level, den, loser, winner, false, loserExcluded);
        var loserIds = new HashSet<UUID>();
        for (var member : loserHousehold) loserIds.add(member.getUUID());
        var winnerHousehold = witnessedHousehold(level, den, winner, loser, true, loserIds);

        var pile = den.pile();
        int packed = 0;
        if (pile != null && pile.food() > 0 && loser.habitat().carrying().isEmpty() && loser.habitat().mouthFreeForLoad()) {
            int maxPack = EmptyNestBalance.packAmount(pile.food(), MouthOccupancy.capacity(loser),
                    Rations.FETCH_MAX, ParentCarry.reservesMouth(loser));
            if (maxPack > 0) packed = loser.habitat().packForMove(pile, maxPack);
        }
        if (!den.takeOver(winner, winnerHousehold, true, true)) {
            if (packed > 0 && pile != null) {
                var back = loser.habitat().useCarriedMoveLoad();
                if (!back.isEmpty()) {
                    var rem = pile.returnFood(back);
                    if (!rem.isEmpty()) loser.spawnAtLocation(rem);
                }
            }
            GameplayLog.event(winner, "habitat", "den takeover outcome=refused den={} winner={} loser={}",
                    den.getBlockPos().toShortString(), winner.getUUID(), loser.getUUID());
            return;
        }
        int treasuresTransferred = 0;
        for (var treasure : level.getEntitiesOfClass(PlacedTreasureEntity.class, den.interior().inflate(1),
                t -> t.isAlive() && !t.item().isEmpty())) {
            if (treasure.owner() != null && loserIds.contains(treasure.owner())) {
                treasure.setOwner(winner.getUUID());
                treasuresTransferred++;
            }
        }
        finishLoserEviction(level, den, winner, loser, loserHousehold, now, true);
        BlockPos winnerOld = null;
        var winnerMove = new ArrayList<YukkuriEntity>();
        for (var member : level.getEntitiesOfClass(YukkuriEntity.class, new AABB(den.getBlockPos()).inflate(48, 12, 48),
                y -> y != winner && y.isAlive() && !y.habitat().roaming() && !loserIds.contains(y.getUUID())
                        && den.related(winner.getUUID(), y.getUUID())
                        && (Senses.sees(y, winner)
                                || Senses.hears(y, winner.getEyePosition(), winner.blockPosition(), Cue.FAMILY_CALL)))) {
            var addr = member.habitat().address();
            if (addr != null && !addr.equals(den.getBlockPos())) {
                if (winnerOld == null) winnerOld = addr;
                if (addr.equals(winnerOld)) winnerMove.add(member);
            }
        }
        if (winnerOld != null && !winnerMove.isEmpty()) {
            winnerMove.add(0, winner);
            SettlementLife.moveHouseholdToDen(winnerOld, den.getBlockPos(), winnerMove, "evict_move");
        }
        HomeClaim.declareHome(winner, den.getBlockPos());
        int foodLeft = pile == null ? 0 : pile.food();
        GameplayLog.event(winner, "habitat",
                "den takeover outcome=taken den={} winner={} loser={} challenger={} scoundrel={} foodPacked={} foodLeft={} treasuresTransferred={}",
                den.getBlockPos().toShortString(), winner.getUUID(), loser.getUUID(), challenger.getUUID(),
                challengerIsScoundrel, packed, foodLeft, treasuresTransferred);
    }

    private static void finishLoserEviction(ServerLevel level, ShelterBlockEntity den, YukkuriEntity winner,
                                            YukkuriEntity loser, List<YukkuriEntity> loserHousehold,
                                            long now, boolean notifyLoserFarewell) {
        var excluded = new HashSet<UUID>();
        excluded.add(winner.getUUID());
        for (var member : loserHousehold) {
            excluded.add(member.getUUID());
            member.habitat().releaseAfterEviction(den);
            member.life().releaseHome();
            if (member.family().adult() && member.habitat().wildLiver()) {
                member.habitat().noteDenEvicted(den.getBlockPos(), now);
                if (member.childhood().canLearnDenSeal()) member.skills().practise(Ability.DEN_SEAL, 2, "den_loss");
            }
        }
        if (notifyLoserFarewell && !loser.isPanicking()) {
            var p = loser.life().personality();
            if (EmptyNestBalance.pleadsOnLoss(p.boldness(), p.attachment(), p.friendliness()))
                Performances.play(loser, "sad.home_farewell", Facts.of("plea_spare_home"));
            else if (EmptyNestBalance.scoundrelScore(p.friendliness(), p.selfControl(), p.boldness()) >= 0.25
                    || p.boldness() >= 65)
                Performances.play(loser, "anger.curse_stamp", Facts.of("contest_yield_complain"));
            else
                Performances.play(loser, "anger.ousted_shrug", Facts.of("den_evicted_shrug"));
        }
        var threatFix = ThreatEvidence.Fix.of(winner, now, false, false);
        for (var member : loserHousehold) {
            if (member.family().adult()) member.family().carry().startFlight("evicted", threatFix);
        }
        notifyNeighborsOfLoss(level, den.getBlockPos(), loser, excluded, now);
        SettlementLife.evictedAndMigrate(den.getBlockPos(), loserHousehold);
    }

    /** Free adult neighbors who see or hear the loss become more likely to seal their own den before leaving. */
    public static void notifyNeighborsOfLoss(ServerLevel level, BlockPos den, YukkuriEntity loser,
                                             Set<UUID> excluded, long now) {
        var box = new AABB(den).inflate(24, 6, 24);
        var center = Vec3.atCenterOf(den);
        for (var peer : level.getEntitiesOfClass(YukkuriEntity.class, box,
                y -> y.isAlive() && y.family().adult() && y.habitat().wildLiver() && !excluded.contains(y.getUUID()))) {
            if (Senses.sees(peer, loser) || Senses.hears(peer, center, null, Cue.THREAT_ALARM))
                peer.habitat().noteNeighborDenLoss(now);
        }
    }

    /**
     * Anchor plus kin linked to {@code den} who are actually inside it, see the contest/anchor/rival,
     * hear the alarm at the mouth, or are carried by a witnessed member. Absent kin keep their address.
     */
    static List<YukkuriEntity> witnessedHousehold(ServerLevel level, ShelterBlockEntity den, YukkuriEntity anchor,
                                                  YukkuriEntity rival, boolean includeUnassignedKin, Set<UUID> exclude) {
        var out = new ArrayList<YukkuriEntity>();
        out.add(anchor);
        var witnessedIds = new HashSet<UUID>();
        witnessedIds.add(anchor.getUUID());
        var groupId = anchor.settlement().groupId();
        var group = anchor.settlement().group();
        boolean familyGroup = group != null && Migration.isSimple(group);
        var mouthCenter = Vec3.atCenterOf(den.entrance());
        var candidates = level.getEntitiesOfClass(YukkuriEntity.class, new AABB(den.getBlockPos()).inflate(32, 8, 32),
                y -> y != anchor && y.isAlive() && !y.habitat().roaming() && !y.profile().houseBody()
                        && !y.profile().dangerToYukkuri() && !exclude.contains(y.getUUID()));
        var linked = new ArrayList<YukkuriEntity>();
        for (var peer : candidates) {
            boolean kin = den.related(anchor.getUUID(), peer.getUUID())
                    || familyGroup && groupId.equals(peer.settlement().groupId());
            if (!kin) continue;
            boolean linkedToDen = den.owns(peer.getUUID()) || den.getBlockPos().equals(peer.habitat().address());
            if (!linkedToDen && !(includeUnassignedKin && peer.habitat().address() == null)) continue;
            linked.add(peer);
            boolean witnessed = EmptyNestBalance.evictionAffectsMember(
                    false,
                    den.holds(peer),
                    Senses.sees(peer, anchor),
                    rival != null && Senses.sees(peer, rival),
                    Senses.hears(peer, mouthCenter, null, Cue.THREAT_ALARM),
                    false);
            if (witnessed) {
                out.add(peer);
                witnessedIds.add(peer.getUUID());
            }
        }
        for (var peer : linked) {
            if (witnessedIds.contains(peer.getUUID())) continue;
            if (peer.getVehicle() instanceof YukkuriEntity carrier && witnessedIds.contains(carrier.getUUID())) {
                out.add(peer);
                witnessedIds.add(peer.getUUID());
            }
        }
        return out;
    }
}
