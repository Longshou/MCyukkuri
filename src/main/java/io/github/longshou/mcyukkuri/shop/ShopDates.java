package io.github.longshou.mcyukkuri.shop;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.GrowthTiming;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.notebook.SurvivalProgress;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.phys.Vec3;

/**
 * The broker's date service. The player pays at the keeper menu and the request is remembered with the shop. A game day later the broker brings
 * one date pet, owned by the shop, next to the player's pet and the two court the ordinary way (an arranged pairing). When the date has run
 * its course the broker baskets the date pet and it is gone. The date pet exists only between that arrival and that basket.
 */
public final class ShopDates {
    public static final int FEE = 6;
    private static final List<YukkuriVariant> PARTNERS = List.of(YukkuriVariant.REIMU, YukkuriVariant.MARISA, YukkuriVariant.CHEN,
            YukkuriVariant.ALICE, YukkuriVariant.PATCHOULI, YukkuriVariant.MYON);

    /** Whether this pet already has a request waiting or a date running at the shop. */
    static boolean booked(ShopRegistry.Entry shop, java.util.UUID pet) { return shop.dates.stream().anyMatch(d -> d.pet().equals(pet)); }

    /** Records a paid request; the caller took the fee. False when the keeper has no shop or the pet is already booked. */
    public static boolean book(HumanNpc broker, java.util.UUID player, YukkuriEntity pet, long paid) {
        if (!(broker.level() instanceof ServerLevel level)) return false;
        var registry = ShopRegistry.get(level);
        var shop = registry.of(broker);
        if (shop == null || booked(shop, pet.getUUID())) return false;
        registry.dates(shop, dates -> dates.add(new ShopRegistry.DateBooking(player, pet.getUUID(), paid, null, 0, false)));
        GameplayLog.event(pet, "shop", "action=date result=booked shop={} player={} due_in={}", shop.id, player, ShopDateClock.WAIT);
        return true;
    }

    /** From the shop's own tick: bring the date pet when due, basket it when the date is over. */
    static void tick(ServerLevel level, ShopRegistry.Entry shop) {
        if (shop.dates.isEmpty()) return;
        long now = level.getGameTime();
        for (var d : new ArrayList<>(shop.dates)) {
            var pet = level.getEntity(d.pet()) instanceof YukkuriEntity y && y.isAlive() && y.pet().ownedBy(d.player()) ? y : null;
            if (d.mate() == null) {
                if (!ShopDateClock.arrives(d.paid(), now)) continue;
                if (ShopDateClock.lapsed(d.paid(), now)) { end(level, shop, d, "lapsed"); refund(level, shop, d); }
                else if (pet != null) arrive(level, shop, d, pet, now);
                continue;
            }
            var mate = level.getEntity(d.mate()) instanceof YukkuriEntity y && y.isAlive() ? y : null;
            if (mate == null) { if (pet != null || ShopDateClock.lapsed(d.since(), now)) end(level, shop, d, "mate_gone"); continue; }
            if (d.parting()) { if (ShopDateClock.parted(d.since(), now)) basket(level, shop, d, mate); }
            else if ((ShopDateClock.over(d.since(), now) || FamilyData.get(level).busyParent(mate.getUUID())) && !mate.dailyLife().inPairContact()) {
                Performances.play(mate, "joy.date_fond", Facts.of("date_fond"));
                ShopRegistry.get(level).dates(shop, dates -> dates.set(dates.indexOf(d), new ShopRegistry.DateBooking(d.player(), d.pet(), d.paid(), d.mate(), now, true)));
            }
        }
    }

    private static void arrive(ServerLevel level, ShopRegistry.Entry shop, ShopRegistry.DateBooking d, YukkuriEntity pet, long now) {
        var variants = new ArrayList<>(PARTNERS);
        Collections.shuffle(variants, new java.util.Random(pet.getRandom().nextLong()));
        if (pet.profile().dangerToYukkuri()) variants = new ArrayList<>(List.of(pet.getVariant()));
        for (var variant : variants) {
            var mate = ModEntities.forVariant(variant).create(level);
            if (mate == null) continue;
            var at = spotBeside(level, mate, pet.position());
            if (at == null) return; // no room beside the pet yet: the broker tries again
            Motor.relocate(mate, at, pet.getYRot() + 180, "shop_date");
            mate.finalizeSpawn(level, level.getCurrentDifficultyAt(pet.blockPosition()), MobSpawnType.COMMAND, null);
            mate.setPersistenceRequired();
            mate.family().initializeGrowthAge(GrowthTiming.ADULT_START);
            mate.life().personality().applyBirthProfile(ShopRestock.petProfile(mate.getRandom()));
            mate.life().setNeed("nutrition", 90); mate.life().setNeed("hygiene", 90);
            Custody.assignRaw(mate, shop.id, Custody.OwnerKind.NPC, Custody.Role.DATE.id());
            if (!pet.family().compatibleWith(mate)) continue;
            if (!level.addFreshEntity(mate)) return;
            long until = now + ShopDateClock.WAIT;
            pet.pet().permitBreeding(mate.getUUID(), until); mate.pet().permitBreeding(pet.getUUID(), until);
            mate.family().arrange(pet.getUUID());
            ShopRegistry.get(level).dates(shop, dates -> dates.set(dates.indexOf(d), new ShopRegistry.DateBooking(d.player(), d.pet(), d.paid(), mate.getUUID(), now, false)));
            Performances.play(mate, "joy.date_meet", Facts.of("date_meet"));
            GameplayLog.event(mate, "shop", "action=date result=arrived shop={} pet={} species={}", shop.id, pet.getUUID(), variant);
            return;
        }
        end(level, shop, d, "no_partner"); refund(level, shop, d);
    }

    /** The broker takes the date pet into a basket and it leaves the world; nothing of it stays behind. */
    private static void basket(ServerLevel level, ShopRegistry.Entry shop, ShopRegistry.DateBooking d, YukkuriEntity mate) {
        if (!recall(level, mate)) return; // refused this time (still busy with something); the next tick asks again
        for (var staff : shop.loadedStaff(level)) staff.swing(InteractionHand.MAIN_HAND);
        var family = FamilyData.get(level); // the player's pet carried: its brood may already be born by now, so the date pet's young count too
        boolean conceived = family.busyParent(mate.getUUID()) || !family.children(mate.getUUID()).isEmpty();
        var player = level.getServer().getPlayerList().getPlayer(d.player());
        if (conceived && player != null) SurvivalProgress.award(player, "shop_date");
        end(level, shop, d, conceived ? "conceived" : "no_result");
        ShopRegistry.get(level).tell(level, d.player(), conceived ? "keeper.date_matched" : "keeper.date_over");
    }

    private static boolean recall(ServerLevel level, YukkuriEntity mate) {
        var custody = YukkuriWorldData.get(level);
        level.sendParticles(ParticleTypes.POOF, mate.getX(), mate.getY() + .3, mate.getZ(), 8, .25, .15, .25, .02);
        var token = custody.capture(mate);
        if (token == null) return false;
        custody.forgetCaptive(token);
        return true;
    }

    /**
     * A date pet found without a booking (its chunk was unloaded while the booking ended, or the record is gone) is basketed away as soon as
     * it is loaded again: no date pet outlives its booking.
     */
    public static void recallStray(YukkuriEntity mate) {
        if (!(mate.level() instanceof ServerLevel level) || !mate.isAlive()) return;
        var id = mate.getUUID();
        for (var shop : ShopRegistry.get(level).shops()) if (shop.dates.stream().anyMatch(d -> id.equals(d.mate()))) return;
        if (recall(level, mate)) GameplayLog.world(level, "shop", "action=date result=recalled pet={}", id);
    }

    private static void end(ServerLevel level, ShopRegistry.Entry shop, ShopRegistry.DateBooking d, String result) {
        ShopRegistry.get(level).dates(shop, dates -> dates.remove(d));
        GameplayLog.world(level, "shop", "action=date result={} shop={} pet={}", result, shop.id, d.pet());
    }

    private static void refund(ServerLevel level, ShopRegistry.Entry shop, ShopRegistry.DateBooking d) {
        var registry = ShopRegistry.get(level);
        registry.owe(shop, d.player(), FEE, true);
        registry.tell(level, d.player(), "keeper.date_refunded", FEE);
    }

    /** Nearest free spot beside the centre, so the arriving animal does not land inside a block. */
    private static Vec3 spotBeside(ServerLevel level, YukkuriEntity mover, Vec3 centre) {
        for (double[] d : new double[][] {{1.1, 0}, {-1.1, 0}, {0, 1.1}, {0, -1.1}}) {
            Vec3 c = centre.add(d[0], 0, d[1]);
            if (level.noCollision(mover, mover.getBoundingBox().move(c.subtract(mover.position())))) return c;
        }
        return null;
    }

    private ShopDates() {}
}
