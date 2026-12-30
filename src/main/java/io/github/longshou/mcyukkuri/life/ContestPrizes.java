package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.settlement.DenTakeover;
import io.github.longshou.mcyukkuri.settlement.ForagePileBlockEntity;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.social.Contest;
import io.github.longshou.mcyukkuri.social.ContestOdds;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;

/** What a bed and a loose food portion are to a {@link Contest}: how badly a body wants them and what the verdict does to it. */
public final class ContestPrizes {
    /** What a den's food is worth to its keeper, 0..100: a larder is always worth a stand. */
    private static final int DEN_GUARD = 55;

    private ContestPrizes() {}

    /** A free bed at its lip: wanted as much as its claimant is tired, more at night, in rain and in the cold. */
    public static Contest.Prize bed(BlockPos bed) {
        return new Contest.Prize() {
            @Override public String kind() { return "bed"; }
            @Override public String where() { return bed.toString(); }
            @Override public boolean present(YukkuriEntity probe) { return NestDoorway.bed(probe, bed) != null; }
            @Override public int need(YukkuriEntity body) { return 100 - Math.round(body.life().energy()); }
            @Override public int importance(YukkuriEntity body) {
                var level = body.level();
                double pull = 28 + 32 * SocialDisposition.ramp(100 - body.life().energy(), 15, 85);
                int weather = (level.isNight() ? 8 : 0) + (level.isRainingAt(bed) ? 7 : 0)
                        + (level.getBiome(body.blockPosition()).value().getBaseTemperature() < .3 ? 7 : 0);
                var nest = NestDoorway.bed(body, bed);
                int grade = nest == null ? 1 : nest.grade();
                return (int) Math.round(Math.clamp(pull + weather + (grade - 1) * 6, 0, 100));
            }
            @Override public String winLine() { return "contest_won_bed"; }
            /** Transfer ownership only when a verdict is actually reached, so an aborted or too-tight contest keeps the prior claim. */
            @Override public void settle(YukkuriEntity body, boolean won, UUID rival) {
                if (won) {
                    var address = GlobalPos.of(body.level().dimension(), bed);
                    if (body.level() instanceof ServerLevel server && server.getEntity(rival) instanceof YukkuriEntity other
                            && address.equals(other.life().home()))
                        other.life().releaseHome();
                }
                body.life().bedVerdict(bed, won, rival);
            }
        };
    }

    /**
     * A den's own food against the thief at its heap, decided by the size of the puff alone. The keeper defends the larder as a
     * matter of course (a fixed pull, whatever its own hunger); the thief wants it as much as it is hungry. The thief that is out-puffed
     * drops what it holds and runs; the one that wins leaves with it, and its keeper is left cowed.
     */
    public static Contest.Prize denFood(BlockPos pile) {
        return new Contest.Prize() {
            @Override public String kind() { return "den_food"; }
            @Override public String where() { return pile.toString(); }
            @Override public boolean present(YukkuriEntity probe) { return probe.level().getBlockEntity(pile) instanceof ForagePileBlockEntity; }
            @Override public int need(YukkuriEntity body) { return body.life().raidDen() == null ? DEN_GUARD : 100 - Math.round(body.life().nutrition()); }
            @Override public int importance(YukkuriEntity body) {
                return body.life().raidDen() == null ? DEN_GUARD : ContestOdds.foodImportance(need(body), 4, true, false);
            }
            @Override public String winLine() { return "contest_won_food"; }
            @Override public boolean puffOnly() { return true; }
            /** The thief's mouth must be free to puff: it puts its stolen mouthful down beside it before the bout. */
            @Override public void opened(YukkuriEntity first, YukkuriEntity second) {
                for (var body : new YukkuriEntity[]{first, second})
                    if (body.life().raidDen() != null) body.life().raidStandOff();
            }
            /** A bout cut short without a verdict gives the thief back its mouthful. */
            @Override public void abandoned(YukkuriEntity first, YukkuriEntity second) {
                for (var body : new YukkuriEntity[]{first, second})
                    if (body.life().raidDen() != null) body.life().raidStandOffEnded();
            }
            @Override public String contestLine(YukkuriEntity speaker) {
                return speaker.life().raidDen() != null ? "contest_puff_raid" : "contest_puff";
            }
            /** A raider's puff is a bandit threat: the existing fierce snarl rides the puff clip instead of the blushing puff. */
            @Override public String puffEntry(YukkuriEntity body) {
                return body.life().raidDen() != null ? "anger.contest_puff_raid_size" : "anger.contest_puff_size";
            }
            /** The thieving bandit is backed only by same-band adults it itself sees now (the shared perception layer from the
             *  thief's own eyes); a mate behind it that merely looks at it gives nothing. The keeper has none. */
            @Override public int backing(YukkuriEntity body, YukkuriEntity rival) {
                if (body.life().raidDen() == null) return 0;
                var group = body.settlement().group();
                if (group == null) return 0;
                return body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(Sight.MAX_VIGILANT_RANGE),
                        y -> y != body && y.isAlive() && y.family().adult() && group.id.equals(y.settlement().groupId())
                                && Senses.sees(body, y)).size();
            }
            @Override public void settle(YukkuriEntity body, boolean won, UUID rival) {
                if (body.life().raidDen() != null) {
                    if (won) body.life().raidHeld();
                    else body.life().raidRepelled(rival);
                } else if (won) body.habitat().raidRepelled(pile);
                else body.mind().felt(EmotionEvent.FRIGHTENED);
            }
        };
    }

    /**
     * A burrow home claimed between a returning owner, a squatter, or a scoundrel evicting residents at home.
     * Plays through all five {@link ContestOdds.Level} outcomes; ownership, food, treasures, sealing lessons,
     * neighbor memory, and eviction migration settle atomically once a verdict is reached.
     */
    public static Contest.Prize denClaim(ShelterBlockEntity den, YukkuriEntity challenger, YukkuriEntity defender,
                                         boolean challengerIsScoundrel) {
        return new Contest.Prize() {
            private boolean resolved;
            @Override public String kind() { return "den_claim"; }
            @Override public String where() { return den.getBlockPos().toString(); }
            @Override public boolean present(YukkuriEntity probe) {
                return !den.isRemoved() && den.sound() && !io.github.longshou.mcyukkuri.settlement.DenBarrier.sealed(den)
                        && den.owns(defender.getUUID());
            }
            @Override public int need(YukkuriEntity body) {
                if (body == defender) return 85;
                if (body.habitat().shelter() == null) return 80;
                return Math.max(55, 100 - Math.round(body.life().energy()));
            }
            @Override public int importance(YukkuriEntity body) {
                var level = body.level();
                int weather = (level.isNight() ? 10 : 0) + (level.isRaining() ? 8 : 0)
                        + (level.getBiome(den.getBlockPos()).value().getBaseTemperature() < .3 ? 7 : 0);
                int base = body == defender ? 74 : (challengerIsScoundrel ? 70 : 62);
                return (int) Math.round(Math.clamp(base + weather, 0, 100));
            }
            @Override public String winLine() { return "contest_won_bed"; }
            @Override public String contestLine(YukkuriEntity speaker) {
                return speaker == challenger && challengerIsScoundrel ? "contest_puff_raid" : "contest_puff";
            }
            @Override public String puffEntry(YukkuriEntity body) {
                return body == challenger && challengerIsScoundrel ? "anger.contest_puff_raid_size" : "anger.contest_puff_size";
            }
            @Override public int backing(YukkuriEntity body, YukkuriEntity rival) {
                return DenTakeover.countVisibleAllies(body, den);
            }
            @Override public void settle(YukkuriEntity body, boolean won, UUID rival) {
                if (!won || resolved) return;
                resolved = true;
                if (!(body.level() instanceof ServerLevel server) || !(server.getEntity(rival) instanceof YukkuriEntity other)) return;
                DenTakeover.resolveContest(den, body, other, challenger, challengerIsScoundrel);
            }
        };
    }

    /**
     * A pet guarding her learned home or master's food bowl against an intruder (stray, wild, or bandit), decided by
     * puff size alone. The defender holds her ground by duty/closeness; the intruder's backing crew counts as seen.
     */
    public static Contest.Prize homeGuard(BlockPos site, int defenderPull, int intruderCrew,
                                          BiConsumer<YukkuriEntity, Boolean> onSettled) {
        return new Contest.Prize() {
            @Override public String kind() { return "home_guard"; }
            @Override public String where() { return site.toString(); }
            @Override public boolean present(YukkuriEntity probe) { return true; }
            @Override public int need(YukkuriEntity body) {
                return body.pet().isPet() ? Math.clamp(defenderPull, 20, 100) : 100 - Math.round(body.life().nutrition());
            }
            @Override public int importance(YukkuriEntity body) {
                return body.pet().isPet() ? Math.clamp(defenderPull, 30, 100)
                        : ContestOdds.foodImportance(need(body), 4, true, false);
            }
            @Override public String winLine() { return "contest_won_food"; }
            @Override public boolean puffOnly() { return true; }
            @Override public int backing(YukkuriEntity body, YukkuriEntity rival) {
                return body.pet().isPet() ? 0 : Math.clamp(intruderCrew, 0, ContestOdds.CREW_CAP);
            }
            @Override public void settle(YukkuriEntity body, boolean won, UUID rival) {
                onSettled.accept(body, won);
            }
        };
    }

    /** The stew on a kotatsu: its keeper defends what it grew, the other wants it as hungry as it is, and hears whether it may have it. */
    public static Contest.Prize stew(YukkuriEntity keeper, Consumer<Boolean> verdict) {
        return new Contest.Prize() {
            @Override public String kind() { return "food"; }
            @Override public String where() { return keeper.blockPosition().toString(); }
            @Override public boolean present(YukkuriEntity probe) { return keeper.isAlive() && keeper.kotatsu().ripe(); }
            @Override public int need(YukkuriEntity body) { return body == keeper ? DEN_GUARD : 100 - Math.round(body.life().nutrition()); }
            @Override public int importance(YukkuriEntity body) {
                return body == keeper ? DEN_GUARD : ContestOdds.foodImportance(need(body), 8, true, false);
            }
            @Override public String winLine() { return "contest_won_food"; }
            @Override public void settle(YukkuriEntity body, boolean won, UUID rival) {
                if (body != keeper) verdict.accept(won);
            }
        };
    }
    /** One portion of loose food too small for both: wanted as much as its claimant is hungry, more when it is tasty and the only food near. */
    public static Contest.Prize food(ItemEntity food) {
        return new Contest.Prize() {
            @Override public String kind() { return "food"; }
            @Override public String where() { return food.blockPosition().toString(); }
            @Override public boolean present(YukkuriEntity probe) { return food.isAlive(); }
            @Override public int need(YukkuriEntity body) { return 100 - Math.round(body.life().nutrition()); }
            @Override public int importance(YukkuriEntity body) {
                int taste = switch (FoodTaste.grade(food.getItem())) {
                    case COARSE -> 0; case ORDINARY -> 4; case FINE -> 8; case TREAT -> 12;
                };
                boolean only = body.level().getEntitiesOfClass(ItemEntity.class, food.getBoundingBox().inflate(8),
                        other -> other != food && other.isAlive() && !other.getItem().isEmpty()).isEmpty();
                // A hungry body with no owner and no other food in sight fights for it fiercely, not like a play bout (E11).
                boolean scarce = only && !body.pet().isPet() && body.life().nutrition() < 45;
                return ContestOdds.foodImportance(100 - Math.round(body.life().nutrition()), taste, only, scarce);
            }
            @Override public String winLine() { return "contest_won_food"; }
            @Override public void settle(YukkuriEntity body, boolean won, UUID rival) { body.life().foodVerdict(food, won, rival); }
        };
    }
}
